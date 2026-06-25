package ws

import (
	"context"
	"encoding/json"
	"fmt"
	"sync"
	"time"

	"github.com/gogf/gf/v2/frame/g"
	"github.com/gogf/gf/v2/net/ghttp"
	"github.com/gorilla/websocket"

	"hiru-backend/internal/service"
)

type sWs struct {
	mu          sync.Mutex
	connections map[string]*ghttp.WebSocket
}

// 会话上下文（内存缓存，5分钟过期）
type sessionContext struct {
	messages  []service.LlmMessage
	memory    string
	updatedAt time.Time
}

var sessionStore sync.Map // userId -> *sessionContext

func New() *sWs {
	return &sWs{
		connections: make(map[string]*ghttp.WebSocket),
	}
}

func init() {
	service.RegisterWs(New())
}

// Chat 处理 WebSocket 长连接
func (s *sWs) Chat(conn *ghttp.WebSocket) error {
	ctx := context.Background()
	g.Log().Info(ctx, "WebSocket connected")

	// 音频缓冲
	var audioBuffer []byte
	var userId int64
	// 当前正在进行的回复任务的取消函数，用于打断
	var currentCancel context.CancelFunc

	// 尝试从 context 获取 userId（中间件注入的）
	// ghttp.WebSocket 升级后 ctx 可能丢失，这里用日志记录即可

	defer func() {
		_ = conn.Close()
		g.Log().Info(ctx, "WebSocket disconnected")
	}()

	for {
		_ = conn.SetReadDeadline(time.Now().Add(45 * time.Second))
		msgType, msg, err := conn.ReadMessage()
		if err != nil {
			g.Log().Errorf(ctx, "WS read error: %v", err)
			return err
		}

		switch msgType {
		case websocket.TextMessage:
			var ctrl struct {
				Type    string `json:"type"`
				History string `json:"history"`
			}
			if err := json.Unmarshal(msg, &ctrl); err == nil {
				g.Log().Infof(ctx, "WS control: type=%s", ctrl.Type)
				switch ctrl.Type {
				case "abort":
					// 打断：取消正在进行的回复任务并清空音频缓冲
					if currentCancel != nil {
						currentCancel()
						currentCancel = nil
					}
					audioBuffer = nil
					g.Log().Info(ctx, "WS abort received, cancelling current reply")

				case "idle_talk":
					// 闲置搭讪
					go s.handleIdleTalk(ctx, conn, userId, ctrl.History)

				case "audio_end":
					// 音频结束，开始识别
					if len(audioBuffer) > 0 {
						// 取消上一个未完成的任务，避免叠加
						if currentCancel != nil {
							currentCancel()
						}
						taskCtx, cancel := context.WithCancel(ctx)
						currentCancel = cancel
						buf := audioBuffer
						go s.processAudio(taskCtx, conn, userId, buf)
						audioBuffer = nil
					}

				case "audio_start":
					// 音频开始：用户开始说话，取消正在进行的回复（打断）
					if currentCancel != nil {
						currentCancel()
						currentCancel = nil
					}
					audioBuffer = nil
					g.Log().Info(ctx, "WS audio_start received")
				}
			}

		case websocket.BinaryMessage:
			// 累积音频数据
			audioBuffer = append(audioBuffer, msg...)
			g.Log().Debugf(ctx, "WS binary: %d bytes, total buffer: %d bytes", len(msg), len(audioBuffer))
		}
	}
}

// processAudio 处理音频：ASR → LLM → TTS → 下发
func (s *sWs) processAudio(ctx context.Context, conn *ghttp.WebSocket, userId int64, audioData []byte) {
	// 1. ASR 识别
	text, err := service.Asr().Recognize(ctx, audioData, 16000)
	if err != nil {
		g.Log().Errorf(ctx, "ASR failed: %v", err)
		s.sendError(conn, "语音识别失败")
		return
	}
	if text == "" {
		g.Log().Info(ctx, "ASR returned empty text, skipping")
		// 通知客户端本轮无有效输入，恢复监听，避免卡死
		s.sendIdle(conn)
		return
	}

	// 2. 获取会话上下文
	sessionKey := fmt.Sprintf("%d", userId)
	var session *sessionContext
	if v, ok := sessionStore.Load(sessionKey); ok {
		session = v.(*sessionContext)
		// 5分钟过期
		if time.Since(session.updatedAt) > 5*time.Minute {
			session = nil
		}
	}
	if session == nil {
		session = &sessionContext{}
	}

	// 添加用户消息
	session.messages = append(session.messages, service.LlmMessage{
		Role:    "user",
		Content: text,
	})
	// 限制上下文长度
	if len(session.messages) > 20 {
		session.messages = session.messages[len(session.messages)-20:]
	}

	// 3. LLM 流式推理 + 逐句 TTS pipeline
	//    每当 LLM 产出一个完整句子，立即合成并下发音频，显著降低首句延迟
	//    复用同一 TTS 连接合成整轮多句，省去每句握手开销
	//    TTS 建连与 LLM 首 token 并行进行，互相隐藏延迟
	var ttsTotal int
	ttsSessionCh := make(chan service.ITtsSession, 1)
	go func() {
		sess, e := service.Tts().NewSession(ctx)
		if e != nil {
			g.Log().Errorf(ctx, "TTS NewSession failed: %v", e)
			ttsSessionCh <- nil
			return
		}
		ttsSessionCh <- sess
	}()

	var ttsSession service.ITtsSession
	ttsSessionReady := false
	llmResp, err := service.Llm().ChatStream(ctx, session.messages, session.memory,
		func(emotion string) {
			// 已被打断则不再下发
			if ctx.Err() != nil {
				return
			}
			// 情绪标签先于正文到达，立即下发，App 在说话前即可切换表情
			g.Log().Infof(ctx, "LLM emotion: %s", emotion)
			s.sendEmotion(conn, emotion)
		},
		func(sentence string) {
			// 已被打断则停止合成与下发
			if ctx.Err() != nil {
				return
			}
			g.Log().Infof(ctx, "LLM sentence: %s", sentence)
			// 首句到达时等待 TTS 连接就绪（通常 LLM 首 token 慢于 TTS 建连，几乎不阻塞）
			if !ttsSessionReady {
				ttsSession = <-ttsSessionCh
				ttsSessionReady = true
			}
			var pcmData []byte
			var serr error
			if ttsSession != nil {
				pcmData, serr = ttsSession.Synthesize(ctx, sentence)
			} else {
				// session 建立失败时回退到单次合成
				pcmData, serr = service.Tts().Synthesize(ctx, sentence, "")
			}
			if serr != nil {
				g.Log().Errorf(ctx, "TTS failed for sentence: %v", serr)
				return
			}
			// 合成完成后再次检查，避免打断后仍下发音频
			if ctx.Err() != nil {
				return
			}
			s.sendAudioChunks(conn, pcmData)
			ttsTotal += len(pcmData)
		})
	// 若 LLM 未产出任何句子，回收可能已建立的连接
	if !ttsSessionReady {
		if sess := <-ttsSessionCh; sess != nil {
			sess.Close()
		}
	} else if ttsSession != nil {
		ttsSession.Close()
	}
	// 已被打断：不再下发回复与结束信号，也不保存对话
	if ctx.Err() != nil {
		g.Log().Info(ctx, "reply cancelled by interruption")
		return
	}
	if err != nil {
		g.Log().Errorf(ctx, "LLM failed: %v", err)
		s.sendError(conn, "AI回复失败")
		return
	}
	g.Log().Infof(ctx, "LLM response: text=%s emotion=%s intensity=%.1f, tts total=%d bytes",
		llmResp.ReplyText, llmResp.Emotion, llmResp.Intensity, ttsTotal)

	// 添加 assistant 消息
	session.messages = append(session.messages, service.LlmMessage{
		Role:    "assistant",
		Content: llmResp.RawText,
	})
	session.updatedAt = time.Now()
	sessionStore.Store(sessionKey, session)

	// 4. 下发 JSON 回复（驱动 Live2D 表情，音频已先行下发）
	viseme := []int{0}
	s.sendReply(conn, llmResp.ReplyText, llmResp.Emotion, llmResp.Intensity, llmResp.EmotionDuration, viseme)

	// 5. 音频全部发送完毕
	s.sendAudioDone(conn)
}

// sendAudioChunks 分片下发 PCM 音频，避免单帧过大
func (s *sWs) sendAudioChunks(conn *ghttp.WebSocket, pcmData []byte) {
	if len(pcmData) == 0 {
		return
	}
	const chunkSize = 32000 // 约 1 秒 PCM
	for offset := 0; offset < len(pcmData); offset += chunkSize {
		end := offset + chunkSize
		if end > len(pcmData) {
			end = len(pcmData)
		}
		_ = conn.WriteMessage(websocket.BinaryMessage, pcmData[offset:end])
	}
}

// handleIdleTalk 处理闲置搭讪
func (s *sWs) handleIdleTalk(ctx context.Context, conn *ghttp.WebSocket, userId int64, history string) {
	sessionKey := fmt.Sprintf("%d", userId)
	var session *sessionContext
	if v, ok := sessionStore.Load(sessionKey); ok {
		session = v.(*sessionContext)
	}
	if session == nil {
		session = &sessionContext{}
	}

	llmResp, err := service.Llm().Chat(ctx, session.messages, session.memory)
	if err != nil {
		g.Log().Errorf(ctx, "Idle talk LLM failed: %v", err)
		s.sendError(conn, "搭讪失败")
		return
	}

	viseme := []int{0}
	s.sendReply(conn, llmResp.ReplyText, llmResp.Emotion, llmResp.Intensity, llmResp.EmotionDuration, viseme)

	if llmResp.ReplyText != "" {
		pcmData, _ := service.Tts().Synthesize(ctx, llmResp.ReplyText, llmResp.Emotion)
		s.sendAudioChunks(conn, pcmData)
		s.sendAudioDone(conn)
	}
}

func (s *sWs) sendAudioDone(conn *ghttp.WebSocket) {
	data, _ := json.Marshal(map[string]string{"type": "audio_done"})
	_ = conn.WriteMessage(websocket.TextMessage, data)
}

// sendIdle 通知客户端本轮无有效输入（ASR 为空），可立即恢复监听
func (s *sWs) sendIdle(conn *ghttp.WebSocket) {
	data, _ := json.Marshal(map[string]string{"type": "idle"})
	_ = conn.WriteMessage(websocket.TextMessage, data)
}

// sendEmotion 在 LLM 产出情绪标签时立即下发，使 App 能在说话前切换表情
func (s *sWs) sendEmotion(conn *ghttp.WebSocket, emotion string) {
	data, _ := json.Marshal(map[string]string{"type": "emotion", "emotion": emotion})
	_ = conn.WriteMessage(websocket.TextMessage, data)
}

func (s *sWs) sendReply(conn *ghttp.WebSocket, text, emotion string, intensity float64, duration int, viseme []int) {
	reply := map[string]interface{}{
		"type":             "reply",
		"text":             text,
		"emotion":          emotion,
		"intensity":        intensity,
		"emotion_duration": duration,
		"viseme":           viseme,
	}
	data, _ := json.Marshal(reply)
	_ = conn.WriteMessage(websocket.TextMessage, data)
}

func (s *sWs) sendError(conn *ghttp.WebSocket, msg string) {
	errMsg := map[string]string{
		"type": "error",
		"msg":  msg,
	}
	data, _ := json.Marshal(errMsg)
	_ = conn.WriteMessage(websocket.TextMessage, data)
}
