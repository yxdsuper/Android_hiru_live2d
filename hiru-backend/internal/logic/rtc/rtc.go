package rtc

import (
	"context"
	"encoding/json"
	"fmt"
	"sync"
	"time"

	"github.com/gogf/gf/v2/frame/g"
	msdk "github.com/livekit/media-sdk"
	"github.com/livekit/protocol/auth"
	protoLogger "github.com/livekit/protocol/logger"
	lksdk "github.com/livekit/server-sdk-go/v2"
	lkmedia "github.com/livekit/server-sdk-go/v2/pkg/media"
	"github.com/pion/webrtc/v4"

	"hiru-backend/internal/service"
)

// 音频采样率：与 ASR/TTS 对齐（16kHz 单声道）
const audioSampleRate = 16000

type sRtc struct {
	mu         sync.RWMutex
	rooms      map[string]*lksdk.Room
	sessions   map[string]*RtcSession
	livekitURL string
	apiKey     string
	apiSecret  string
	ticker     *time.Ticker
	tickerStop chan struct{}
}

// RtcSession 单个用户的 RTC 会话上下文
type RtcSession struct {
	UserID      string
	Room        *lksdk.Room
	AudioBuffer []byte                 // 累积的人声 PCM（16k 单声道，audio_start~audio_end 之间）
	Capturing   bool                   // 是否正在采集人声（VAD 已触发）
	PreRoll     []byte                 // 环形缓冲：最近 300ms 音频，audio_start 时刷入 AudioBuffer
	TtsTrack    *lkmedia.PCMLocalTrack // TTS 下行音频轨
	CancelFunc  context.CancelFunc
	Messages    []service.LlmMessage
	Memory      string
	UpdatedAt   time.Time
	mu          sync.Mutex
}

const preRollMaxBytes = 16000 // 500ms @ 16k mono 16bit = 16000 bytes（覆盖 Silero 触发延迟 + 防抖）

func New() *sRtc {
	return &sRtc{
		rooms:      make(map[string]*lksdk.Room),
		sessions:   make(map[string]*RtcSession),
		tickerStop: make(chan struct{}),
	}
}

func init() {
	service.RegisterRtc(New())
}

// Init 从配置初始化 LiveKit 连接参数，并启动定时清理任务
func (s *sRtc) Init(ctx context.Context) error {
	cfg := g.Cfg()
	s.livekitURL = cfg.MustGet(ctx, "livekit.url").String()
	s.apiKey = cfg.MustGet(ctx, "livekit.apiKey").String()
	s.apiSecret = cfg.MustGet(ctx, "livekit.apiSecret").String()

	if s.livekitURL == "" || s.apiKey == "" || s.apiSecret == "" {
		return fmt.Errorf("livekit config missing")
	}

	// 启动定时清理：每 5 分钟检查一次超时的 session
	s.ticker = time.NewTicker(5 * time.Minute)
	go s.cleanupLoop()

	g.Log().Info(ctx, "LiveKit RTC initialized, url=", s.livekitURL)
	return nil
}

// GenerateToken 生成 LiveKit 连接 Token
func (s *sRtc) GenerateToken(ctx context.Context, identity, roomName string) (string, string, error) {
	at := auth.NewAccessToken(s.apiKey, s.apiSecret)
	grant := &auth.VideoGrant{
		RoomJoin: true,
		Room:     roomName,
	}
	canPublish := true
	canSubscribe := true
	grant.CanPublish = &canPublish
	grant.CanSubscribe = &canSubscribe

	at.SetVideoGrant(grant).
		SetIdentity(identity).
		SetValidFor(24 * time.Hour)

	token, err := at.ToJWT()
	if err != nil {
		return "", "", fmt.Errorf("generate livekit token failed: %w", err)
	}
	return token, s.livekitURL, nil
}

// cleanupLoop 定时清理超时的 session（App 异常退出未通知后端的情况）
func (s *sRtc) cleanupLoop() {
	for {
		select {
		case <-s.ticker.C:
			s.cleanupStaleSessions()
		case <-s.tickerStop:
			return
		}
	}
}

// cleanupStaleSessions 清理超过 10 分钟未活跃的 session
func (s *sRtc) cleanupStaleSessions() {
	ctx := context.Background()
	now := time.Now()
	var toRemove []string

	s.mu.RLock()
	for userId, sess := range s.sessions {
		if now.Sub(sess.UpdatedAt) > 10*time.Minute {
			toRemove = append(toRemove, userId)
		}
	}
	s.mu.RUnlock()

	for _, userId := range toRemove {
		g.Log().Info(ctx, "RTC auto cleanup stale session", userId)
		s.LeaveRoom(userId)
	}
}

// JoinRoom 用户加入 RTC 房间
func (s *sRtc) JoinRoom(ctx context.Context, userId string) error {
	s.mu.Lock()
	defer s.mu.Unlock()

	if _, ok := s.sessions[userId]; ok {
		return nil
	}

	roomName := fmt.Sprintf("hiru-room-%s", userId)
	participantName := fmt.Sprintf("ai-%s", userId)

	sess := &RtcSession{
		UserID:    userId,
		Messages:  make([]service.LlmMessage, 0),
		UpdatedAt: time.Now(),
	}

	// 注册房间回调：接收 App 音频轨 + DataChannel 信令
	cb := &lksdk.RoomCallback{
		ParticipantCallback: lksdk.ParticipantCallback{
			OnTrackSubscribed: func(track *webrtc.TrackRemote, pub *lksdk.RemoteTrackPublication, rp *lksdk.RemoteParticipant) {
				if track.Kind() != webrtc.RTPCodecTypeAudio {
					return
				}
				g.Log().Info(ctx, "RTC mic track subscribed from", rp.Identity())
				// 用 PCMRemoteTrack 把 Opus 解码 + 重采样到 16k 单声道，写入 session writer
				writer := &asrPcmWriter{sess: sess, srv: s}
				_, err := lkmedia.NewPCMRemoteTrack(track, writer,
					lkmedia.WithTargetSampleRate(audioSampleRate),
					lkmedia.WithTargetChannels(1),
				)
				if err != nil {
					g.Log().Error(ctx, "create PCMRemoteTrack failed:", err)
				}
			},
			OnDataReceived: func(data []byte, params lksdk.DataReceiveParams) {
				s.handleDataPacket(sess, data)
			},
		},
	}

	room, err := lksdk.ConnectToRoom(s.livekitURL, lksdk.ConnectInfo{
		APIKey:              s.apiKey,
		APISecret:           s.apiSecret,
		RoomName:            roomName,
		ParticipantIdentity: participantName,
	}, cb)
	if err != nil {
		return fmt.Errorf("connect to livekit room failed: %w", err)
	}
	sess.Room = room

	// 发布 TTS 下行音频轨（PCM 16k 单声道 → 自动 Opus 编码）
	ttsTrack, err := lkmedia.NewPCMLocalTrack(audioSampleRate, 1, protoLogger.GetLogger())
	if err != nil {
		room.Disconnect()
		return fmt.Errorf("create TTS track failed: %w", err)
	}
	if _, err = room.LocalParticipant.PublishTrack(ttsTrack, &lksdk.TrackPublicationOptions{Name: "tts"}); err != nil {
		room.Disconnect()
		return fmt.Errorf("publish TTS track failed: %w", err)
	}
	sess.TtsTrack = ttsTrack

	s.rooms[userId] = room
	s.sessions[userId] = sess

	g.Log().Info(ctx, "RTC room joined", userId, "room:", roomName)
	return nil
}

// asrPcmWriter 实现 PCMRemoteTrackWriter：接收解码后的 16k PCM，按 VAD 信令累积
type asrPcmWriter struct {
	sess *RtcSession
	srv  *sRtc
}

func (w *asrPcmWriter) WriteSample(sample msdk.PCM16Sample) error {
	w.sess.mu.Lock()
	defer w.sess.mu.Unlock()
	// PCM16Sample 是 []int16，转小端 byte
	buf := make([]byte, len(sample)*2)
	for i, v := range sample {
		buf[i*2] = byte(v)
		buf[i*2+1] = byte(v >> 8)
	}
	if !w.sess.Capturing {
		// 未在采集：写入预滚环形缓冲（保留最近 300ms），audio_start 时刷入
		w.sess.PreRoll = append(w.sess.PreRoll, buf...)
		if len(w.sess.PreRoll) > preRollMaxBytes {
			w.sess.PreRoll = w.sess.PreRoll[len(w.sess.PreRoll)-preRollMaxBytes:]
		}
		return nil
	}
	// 采集中：累积到 AudioBuffer
	w.sess.AudioBuffer = append(w.sess.AudioBuffer, buf...)
	return nil
}

func (w *asrPcmWriter) Close() error { return nil }

// LeaveRoom 用户离开房间
func (s *sRtc) LeaveRoom(userId string) {
	s.mu.Lock()
	defer s.mu.Unlock()

	if sess, ok := s.sessions[userId]; ok {
		if sess.CancelFunc != nil {
			sess.CancelFunc()
		}
		if sess.TtsTrack != nil {
			sess.TtsTrack.Close()
		}
		sess.Room.Disconnect()
		delete(s.sessions, userId)
		delete(s.rooms, userId)
	}
}

// handleDataPacket 处理 DataChannel 信令
func (s *sRtc) handleDataPacket(sess *RtcSession, data []byte) {
	ctx := context.Background()

	var msg map[string]interface{}
	if err := json.Unmarshal(data, &msg); err != nil {
		return
	}

	msgType, _ := msg["type"].(string)
	switch msgType {
	case "audio_start":
		// 打断正在进行的回复
		if sess.CancelFunc != nil {
			sess.CancelFunc()
			sess.CancelFunc = nil
		}
		// 立即清空 TTS 播放队列，停止正在播放的音频
		if sess.TtsTrack != nil {
			sess.TtsTrack.ClearQueue()
		}
		sess.mu.Lock()
		sess.AudioBuffer = nil
		// 刷入预滚缓冲（包含 audio_start 前的音频，避免丢第一个字）
		if len(sess.PreRoll) > 0 {
			sess.AudioBuffer = append(sess.AudioBuffer, sess.PreRoll...)
			sess.PreRoll = nil
		}
		sess.Capturing = true // 开始采集人声
		sess.mu.Unlock()
		g.Log().Info(ctx, "RTC audio_start (capture on, preroll=%d bytes)", sess.UserID, len(sess.AudioBuffer))

	case "audio_end":
		sess.mu.Lock()
		sess.Capturing = false // 停止采集
		buf := sess.AudioBuffer
		sess.AudioBuffer = nil
		sess.mu.Unlock()
		g.Log().Info(ctx, "RTC audio_end, captured bytes:", len(buf))
		if len(buf) > 0 {
			go s.processAudio(ctx, sess, buf)
		}

	case "interrupt":
		if sess.CancelFunc != nil {
			sess.CancelFunc()
			sess.CancelFunc = nil
		}
		if sess.TtsTrack != nil {
			sess.TtsTrack.ClearQueue()
		}
		g.Log().Info(ctx, "RTC interrupt received", sess.UserID)

	case "leave":
		// 客户端主动退出房间
		g.Log().Info(ctx, "RTC leave received", sess.UserID)
		s.LeaveRoom(sess.UserID)
	}
}

// SendDataPacket 通过 DataChannel 发送消息
func (s *sRtc) SendDataPacket(userId string, data interface{}) error {
	s.mu.RLock()
	sess, ok := s.sessions[userId]
	s.mu.RUnlock()
	if !ok {
		return fmt.Errorf("session not found: %s", userId)
	}

	payload, err := json.Marshal(data)
	if err != nil {
		return err
	}

	return sess.Room.LocalParticipant.PublishData(payload, lksdk.WithDataPublishTopic("hiru"))
}

// processAudio 处理音频：ASR → LLM → TTS
func (s *sRtc) processAudio(ctx context.Context, sess *RtcSession, audioData []byte) {
	taskCtx, cancel := context.WithCancel(ctx)
	sess.CancelFunc = cancel
	defer func() {
		sess.CancelFunc = nil
	}()

	g.Log().Info(ctx, "Processing audio", len(audioData), "bytes")

	// Step 1: ASR 识别（16kHz PCM）
	asrResult, err := service.Asr().Recognize(taskCtx, audioData, 16000)
	if err != nil {
		g.Log().Error(ctx, "ASR failed:", err)
		s.SendDataPacket(sess.UserID, g.Map{"type": "idle"})
		return
	}
	if asrResult == "" {
		// ASR 未识别到有效内容（咳嗽、环境噪音等），静默丢弃
		// 不打断数字人：audio_start 时已清空 TTS，这里不发 idle 避免 UI 闪烁
		// 用户可自然再次说话触发新一轮识别
		g.Log().Info(ctx, "ASR returned empty, discarding silently")
		return
	}
	g.Log().Info(ctx, "ASR result:", asrResult)

	// Step 2: 更新会话上下文
	sess.Messages = append(sess.Messages, service.LlmMessage{Role: "user", Content: asrResult})
	sess.UpdatedAt = time.Now()

	// 通知客户端进入"思考/回复"状态
	s.SendDataPacket(sess.UserID, g.Map{"type": "thinking"})

	// 建立可复用的 TTS 会话（一轮回复多句共用一条连接）
	ttsSess, ttsErr := service.Tts().NewSession(taskCtx)
	if ttsErr != nil {
		g.Log().Error(ctx, "TTS session create failed:", ttsErr)
	}
	defer func() {
		if ttsSess != nil {
			ttsSess.Close()
		}
	}()

	// Step 3: 流式 LLM + TTS
	var currentEmotion string
	llmResp, err := service.Llm().ChatStream(taskCtx, sess.Messages, sess.Memory,
		func(emotion string) {
			currentEmotion = emotion
			// 实时推送表情标签
			s.SendDataPacket(sess.UserID, g.Map{"type": "emotion", "emotion": emotion})
		},
		func(sentence string) {
			// 发送文本分片（驱动字幕/唇形）
			s.SendDataPacket(sess.UserID, g.Map{"type": "reply_chunk", "text": sentence})
			// TTS 合成并通过 LiveKit 音频轨发布（libwebrtc 在 App 侧做 AEC 参考）
			if ttsSess == nil || sess.TtsTrack == nil {
				return
			}
			pcm, e := ttsSess.Synthesize(taskCtx, sentence)
			if e != nil {
				g.Log().Error(ctx, "TTS synth failed:", e)
				return
			}
			s.writePCMToTrack(sess, pcm)
			g.Log().Info(ctx, "TTS sentence pushed:", sentence, "emotion:", currentEmotion)
		},
	)
	if err != nil {
		// context canceled 是打断时的正常行为，降级为 debug 避免误导
		if ctx.Err() == context.Canceled {
			g.Log().Debug(ctx, "LLM stream canceled (barge-in)")
		} else {
			g.Log().Error(ctx, "LLM stream failed:", err)
			s.SendDataPacket(sess.UserID, g.Map{"type": "idle"})
		}
		return
	}

	// 更新记忆
	sess.Memory = llmResp.RawText
	s.SendDataPacket(sess.UserID, g.Map{"type": "reply_done"})
}

// writePCMToTrack 把 16k 单声道小端 PCM 字节写入 TTS 轨（分帧避免一次写入过大）
func (s *sRtc) writePCMToTrack(sess *RtcSession, pcm []byte) {
	if sess.TtsTrack == nil || len(pcm) < 2 {
		return
	}
	// 转 []int16（小端）
	n := len(pcm) / 2
	samples := make(msdk.PCM16Sample, n)
	for i := 0; i < n; i++ {
		samples[i] = int16(pcm[i*2]) | int16(pcm[i*2+1])<<8
	}
	// 按 20ms 帧写入（16000 * 0.02 = 320 样本/帧）
	const frame = audioSampleRate / 50
	for off := 0; off < len(samples); off += frame {
		end := off + frame
		if end > len(samples) {
			end = len(samples)
		}
		if err := sess.TtsTrack.WriteSample(samples[off:end]); err != nil {
			g.Log().Error(context.Background(), "TTS WriteSample failed:", err)
			return
		}
	}
}
