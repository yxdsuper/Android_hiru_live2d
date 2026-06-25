package tts

import (
	"context"
	"encoding/binary"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"strings"
	"time"

	"github.com/gogf/gf/v2/errors/gerror"
	"github.com/gogf/gf/v2/frame/g"
	"github.com/gorilla/websocket"

	"hiru-backend/internal/service"
)

// 火山引擎 TTS 二进制协议常量
const (
	ttsProtocolVersion byte = 0x01
	ttsHeaderSize      byte = 0x01

	// Message type（高 4 bit）
	ttsMsgFullClientReq  byte = 0x01 // Full Client Request
	ttsMsgFullServerRes  byte = 0x09 // Full Server Response
	ttsMsgAudioServerRes byte = 0x0B // Audio Only Server Response
	ttsMsgServerError    byte = 0x0F // Server Error

	// Message type specific flags（低 4 bit）
	ttsFlagWithEvent byte = 0x04 // payload 前带 4 字节 event number

	// 序列化方式
	ttsSerializeRaw  byte = 0x00
	ttsSerializeJSON byte = 0x01
	ttsCompressNone  byte = 0x00

	// 客户端事件
	eventStartConnection  int32 = 1
	eventFinishConnection int32 = 2
	eventStartSession     int32 = 100
	eventFinishSession    int32 = 102
	eventTaskRequest      int32 = 200

	// 服务端事件
	eventConnectionStarted int32 = 50
	eventConnectionFailed  int32 = 51
	eventSessionStarted    int32 = 150
	eventSessionFinished   int32 = 152
	eventSessionFailed     int32 = 153
	eventTTSSentenceStart  int32 = 350
	eventTTSSentenceEnd    int32 = 351
	eventTTSResponse       int32 = 352
)

type sTts struct{}

func New() *sTts {
	return &sTts{}
}

func init() {
	service.RegisterTts(New())
}

// dialTtsConn 建立 WebSocket 连接并完成 StartConnection 握手
// 返回的连接可用于多次 session（连接复用）
func dialTtsConn(ctx context.Context) (*websocket.Conn, error) {
	appId := g.Cfg().MustGet(ctx, "tts.appId").String()
	token := g.Cfg().MustGet(ctx, "tts.token").String()
	address := g.Cfg().MustGet(ctx, "tts.address").String()
	uri := g.Cfg().MustGet(ctx, "tts.uri").String()
	resourceId := g.Cfg().MustGet(ctx, "tts.resourceId").String()

	if appId == "" || token == "" {
		return nil, gerror.New("TTS 配置不完整")
	}

	wsUrl := address + uri
	header := http.Header{}
	header.Set("X-Api-Resource-Id", resourceId)
	header.Set("X-Api-Connect-Id", fmt.Sprintf("hiru-tts-%d", time.Now().UnixNano()))

	// 自动判断鉴权方式
	if len(token) == 36 && strings.Contains(token, "-") {
		header.Set("X-Api-Key", token)
	} else {
		header.Set("X-Api-App-Key", appId)
		header.Set("X-Api-Access-Key", token)
	}

	dialer := websocket.Dialer{HandshakeTimeout: 10 * time.Second}
	conn, resp, err := dialer.Dial(wsUrl, header)
	if err != nil {
		respBody := ""
		if resp != nil {
			respBody = fmt.Sprintf("status=%d", resp.StatusCode)
			body, _ := io.ReadAll(resp.Body)
			if len(body) > 0 {
				respBody += fmt.Sprintf(" body=%s", string(body))
			}
			resp.Body.Close()
		}
		g.Log().Errorf(ctx, "TTS WebSocket dial failed: %v, url=%s, %s", err, wsUrl, respBody)
		return nil, gerror.Wrapf(err, "TTS 连接失败 %s", respBody)
	}

	// StartConnection（连接级握手，整个连接生命周期只需一次）
	conn.SetWriteDeadline(time.Now().Add(10 * time.Second))
	if err := conn.WriteMessage(websocket.BinaryMessage,
		buildTtsFrame(eventStartConnection, "", []byte("{}"))); err != nil {
		conn.Close()
		return nil, gerror.Wrap(err, "TTS StartConnection 发送失败")
	}
	conn.SetReadDeadline(time.Now().Add(10 * time.Second))
	if _, ev, _, err := readTtsMessage(conn); err != nil {
		conn.Close()
		return nil, gerror.Wrap(err, "TTS StartConnection 响应失败")
	} else if ev != eventConnectionStarted {
		g.Log().Debugf(ctx, "TTS connection event: %d", ev)
	}
	g.Log().Debug(ctx, "TTS connected")
	return conn, nil
}

// synthesizeOnConn 在已建立的连接上执行一次完整 session 合成一句文本
func synthesizeOnConn(ctx context.Context, conn *websocket.Conn, text string) ([]byte, error) {
	if text == "" {
		return nil, nil
	}
	sessionId := fmt.Sprintf("hiru-%d", time.Now().UnixNano())

	// StartSession
	sessionPayload, _ := json.Marshal(map[string]interface{}{
		"event":     eventStartSession,
		"namespace": "BidirectionalTTS",
		"req_params": map[string]interface{}{
			"speaker": "zh_female_vv_uranus_bigtts",
			"audio_params": map[string]interface{}{
				"format":      "pcm",
				"sample_rate": 16000,
			},
		},
	})
	conn.SetWriteDeadline(time.Now().Add(10 * time.Second))
	if err := conn.WriteMessage(websocket.BinaryMessage,
		buildTtsFrame(eventStartSession, sessionId, sessionPayload)); err != nil {
		return nil, gerror.Wrap(err, "TTS StartSession 发送失败")
	}
	conn.SetReadDeadline(time.Now().Add(10 * time.Second))
	if _, ev, _, err := readTtsMessage(conn); err != nil {
		return nil, gerror.Wrap(err, "TTS StartSession 响应失败")
	} else if ev == eventSessionFailed {
		return nil, gerror.New("TTS StartSession 被拒绝")
	}
	g.Log().Debug(ctx, "TTS session started")

	// TaskRequest（提交合成文本）
	taskPayload, _ := json.Marshal(map[string]interface{}{
		"event":     eventTaskRequest,
		"namespace": "BidirectionalTTS",
		"req_params": map[string]interface{}{
			"text":    text,
			"speaker": "zh_female_vv_uranus_bigtts",
			"audio_params": map[string]interface{}{
				"format":      "pcm",
				"sample_rate": 16000,
			},
		},
	})
	conn.SetWriteDeadline(time.Now().Add(10 * time.Second))
	if err := conn.WriteMessage(websocket.BinaryMessage,
		buildTtsFrame(eventTaskRequest, sessionId, taskPayload)); err != nil {
		return nil, gerror.Wrap(err, "TTS TaskRequest 发送失败")
	}
	g.Log().Debugf(ctx, "TTS task request sent, text=%s", text)

	// FinishSession（通知文本发送完毕，触发合成）
	finishPayload, _ := json.Marshal(map[string]interface{}{
		"event": eventFinishSession,
	})
	conn.SetWriteDeadline(time.Now().Add(10 * time.Second))
	if err := conn.WriteMessage(websocket.BinaryMessage,
		buildTtsFrame(eventFinishSession, sessionId, finishPayload)); err != nil {
		return nil, gerror.Wrap(err, "TTS FinishSession 发送失败")
	}

	// 接收音频数据，直到 SessionFinished
	var audioData []byte
	conn.SetReadDeadline(time.Now().Add(30 * time.Second))
	for {
		msgType, event, payload, err := readTtsMessage(conn)
		if err != nil {
			break
		}

		switch msgType {
		case ttsMsgAudioServerRes:
			audioData = append(audioData, payload...)
			g.Log().Debugf(ctx, "TTS audio chunk: %d bytes, total: %d", len(payload), len(audioData))
		case ttsMsgFullServerRes:
			g.Log().Debugf(ctx, "TTS server event: %d", event)
			if event == eventSessionFinished || event == eventSessionFailed {
				goto done
			}
		case ttsMsgServerError:
			return nil, gerror.Newf("TTS 服务端错误: %s", string(payload))
		}
	}
done:
	g.Log().Infof(ctx, "TTS synthesized %d bytes audio for text: %s", len(audioData), text)
	return audioData, nil
}

// Synthesize 文本转语音，调用火山引擎双向流式 TTS（单次合成，自建自关连接）
// 返回 PCM 16k 单声道音频数据
func (s *sTts) Synthesize(ctx context.Context, text, emotion string) ([]byte, error) {
	if text == "" {
		return nil, nil
	}
	conn, err := dialTtsConn(ctx)
	if err != nil {
		return nil, err
	}
	defer conn.Close()
	return synthesizeOnConn(ctx, conn, text)
}

// ttsSession 复用同一 WebSocket 连接的 TTS 会话
type ttsSession struct {
	conn *websocket.Conn
}

// NewSession 建立可复用的 TTS 连接会话
func (s *sTts) NewSession(ctx context.Context) (service.ITtsSession, error) {
	conn, err := dialTtsConn(ctx)
	if err != nil {
		return nil, err
	}
	return &ttsSession{conn: conn}, nil
}

// Synthesize 在复用连接上合成一句文本
func (t *ttsSession) Synthesize(ctx context.Context, text string) ([]byte, error) {
	return synthesizeOnConn(ctx, t.conn, text)
}

// Close 关闭复用连接
func (t *ttsSession) Close() {
	if t.conn != nil {
		t.conn.Close()
		t.conn = nil
	}
}

// buildTtsFrame 构建火山引擎 TTS 二进制协议帧（Full Client Request + JSON + WithEvent）
// 结构: [4B header] [4B event int32] [4B session_id_size + session_id]? [4B payload_size] [payload]
// 注意：connection 级事件（StartConnection/FinishConnection）不带 session_id
func buildTtsFrame(event int32, sessionId string, payload []byte) []byte {
	carriesSession := event >= 100 // 100+ 为 session 级事件

	size := 4 + 4 // header + event
	if carriesSession {
		size += 4 + len(sessionId) // session_id_size + session_id
	}
	size += 4 + len(payload) // payload_size + payload

	frame := make([]byte, size)
	frame[0] = (ttsProtocolVersion << 4) | ttsHeaderSize
	frame[1] = (ttsMsgFullClientReq << 4) | ttsFlagWithEvent
	frame[2] = (ttsSerializeJSON << 4) | ttsCompressNone
	frame[3] = 0x00

	offset := 4
	binary.BigEndian.PutUint32(frame[offset:], uint32(event))
	offset += 4

	if carriesSession {
		binary.BigEndian.PutUint32(frame[offset:], uint32(len(sessionId)))
		offset += 4
		copy(frame[offset:], []byte(sessionId))
		offset += len(sessionId)
	}

	binary.BigEndian.PutUint32(frame[offset:], uint32(len(payload)))
	offset += 4
	copy(frame[offset:], payload)

	return frame
}

// readTtsMessage 读取并解析火山引擎 TTS 响应帧
// 返回: message_type, event, payload, error
func readTtsMessage(conn *websocket.Conn) (byte, int32, []byte, error) {
	_, data, err := conn.ReadMessage()
	if err != nil {
		return 0, 0, nil, err
	}
	if len(data) < 4 {
		return 0, 0, nil, fmt.Errorf("message too short: %d bytes", len(data))
	}

	msgType := (data[1] >> 4) & 0x0F
	flags := data[1] & 0x0F
	offset := 4

	var event int32
	if flags&ttsFlagWithEvent != 0 {
		if offset+4 > len(data) {
			return msgType, 0, nil, nil
		}
		event = int32(binary.BigEndian.Uint32(data[offset : offset+4]))
		offset += 4
	}

	// 错误帧：header 后是 4 字节 error code
	if msgType == ttsMsgServerError {
		if offset+4 <= len(data) {
			offset += 4 // skip error code
		}
		if offset+4 > len(data) {
			return msgType, event, nil, nil
		}
		payloadSize := int(binary.BigEndian.Uint32(data[offset : offset+4]))
		offset += 4
		if offset+payloadSize > len(data) {
			return msgType, event, data[offset:], nil
		}
		return msgType, event, data[offset : offset+payloadSize], nil
	}

	// session 级事件带 session_id（4 字节长度 + 内容）
	if event >= 100 {
		if offset+4 > len(data) {
			return msgType, event, nil, nil
		}
		sessionIdSize := int(binary.BigEndian.Uint32(data[offset : offset+4]))
		offset += 4
		offset += sessionIdSize
	}

	if offset+4 > len(data) {
		return msgType, event, nil, nil
	}
	payloadSize := int(binary.BigEndian.Uint32(data[offset : offset+4]))
	offset += 4
	if offset+payloadSize > len(data) {
		return msgType, event, data[offset:], nil
	}

	return msgType, event, data[offset : offset+payloadSize], nil
}
