package asr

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

// 火山引擎 ASR 二进制协议常量
const (
	protocolVersion  byte = 0x01
	headerSize       byte = 0x01
	msgFullClientReq byte = 0x01 // Full Client Request
	msgAudioOnlyReq  byte = 0x02 // Audio Only Request
	msgFullServerRes byte = 0x09 // Full Server Response
	msgServerError   byte = 0x0F // Server Error

	flagNoSeq      byte = 0x00 // 无 sequence
	flagPosSeq     byte = 0x01 // 有正 sequence
	flagNoSeqLast  byte = 0x02 // 无 sequence, 最后一包
	flagNegSeqLast byte = 0x03 // 有负 sequence, 最后一包

	serializeJSON byte = 0x01
	serializeRaw  byte = 0x00
	compressNone  byte = 0x00
)

type sAsr struct{}

func New() *sAsr {
	return &sAsr{}
}

func init() {
	service.RegisterAsr(New())
}

// Recognize 接收 PCM 音频，调用火山引擎大模型流式 ASR
func (s *sAsr) Recognize(ctx context.Context, pcmData []byte, sampleRate int) (string, error) {
	if len(pcmData) == 0 {
		return "", nil
	}

	appId := g.Cfg().MustGet(ctx, "asr.appId").String()
	token := g.Cfg().MustGet(ctx, "asr.token").String()
	address := g.Cfg().MustGet(ctx, "asr.address").String()
	uri := g.Cfg().MustGet(ctx, "asr.uri").String()
	resourceId := g.Cfg().MustGet(ctx, "asr.resourceId").String()

	if appId == "" || token == "" {
		return "", gerror.New("ASR 配置不完整")
	}

	// 1. 建立 WebSocket 连接
	wsUrl := address + uri
	header := http.Header{}
	header.Set("X-Api-Resource-Id", resourceId)
	header.Set("X-Api-Connect-Id", fmt.Sprintf("hiru-asr-%d", time.Now().UnixNano()))

	// 判断鉴权方式：token 含 "-" 且长度 36 时为新版 API Key
	if len(token) == 36 && strings.Contains(token, "-") {
		header.Set("X-Api-Key", token)
		g.Log().Debug(ctx, "ASR using X-Api-Key (new console)")
	} else {
		header.Set("X-Api-App-Key", appId)
		header.Set("X-Api-Access-Key", token)
		g.Log().Debug(ctx, "ASR using X-Api-App-Key+X-Api-Access-Key (legacy console)")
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
		g.Log().Errorf(ctx, "ASR WebSocket dial failed: %v, url=%s, %s", err, wsUrl, respBody)
		return "", gerror.Wrapf(err, "ASR 连接失败 %s", respBody)
	}
	defer conn.Close()

	// 2. 发送 FullClientRequest（JSON 配置），带正向 sequence=1
	configPayload, _ := json.Marshal(map[string]interface{}{
		"user": map[string]string{"uid": "hiru-user"},
		"audio": map[string]interface{}{
			"format":  "pcm",
			"rate":    sampleRate,
			"bits":    16,
			"channel": 1,
		},
		"request": map[string]interface{}{
			"model_name":  "bigmodel",
			"enable_itn":  true,
			"enable_punc": true,
		},
	})

	conn.SetWriteDeadline(time.Now().Add(10 * time.Second))
	if err := conn.WriteMessage(websocket.BinaryMessage, buildFrame(msgFullClientReq, flagPosSeq, serializeJSON, 1, configPayload)); err != nil {
		return "", gerror.Wrap(err, "ASR 发送配置失败")
	}
	g.Log().Debugf(ctx, "ASR sent config, payload size=%d", len(configPayload))

	// 3. 分片发送音频数据（每包 200ms = 6400 bytes at 16kHz/16bit/mono）
	chunkSize := sampleRate * 2 * 200 / 1000 // 200ms
	if chunkSize < 3200 {
		chunkSize = 3200
	}

	seq := int32(2) // 配置包用了 seq=1，音频从 2 开始
	for offset := 0; offset < len(pcmData); offset += chunkSize {
		end := offset + chunkSize
		if end > len(pcmData) {
			end = len(pcmData)
		}
		chunk := pcmData[offset:end]

		// 判断是否最后一包
		isLast := end >= len(pcmData)
		var frame []byte
		if isLast {
			// 最后一包：负 sequence，标记音频结束
			frame = buildFrame(msgAudioOnlyReq, flagNegSeqLast, serializeRaw, -seq, chunk)
		} else {
			frame = buildFrame(msgAudioOnlyReq, flagPosSeq, serializeRaw, seq, chunk)
		}

		conn.SetWriteDeadline(time.Now().Add(10 * time.Second))
		if err := conn.WriteMessage(websocket.BinaryMessage, frame); err != nil {
			return "", gerror.Wrap(err, "ASR 发送音频失败")
		}
		seq++
		if !isLast {
			// 音频已录制完整，快速发包即可，仅留少量间隔避免服务端限流
			time.Sleep(10 * time.Millisecond)
		}
	}
	g.Log().Debugf(ctx, "ASR sent %d bytes PCM, waiting for result", len(pcmData))

	// 4. 接收识别结果
	conn.SetReadDeadline(time.Now().Add(15 * time.Second))
	var resultText string
	for {
		_, data, err := conn.ReadMessage()
		if err != nil {
			// 连接关闭时返回已识别到的结果（可能为空）
			break
		}
		if len(data) < 4 {
			continue
		}

		msgType := (data[1] >> 4) & 0x0F
		flags := data[1] & 0x0F

		// 解析 payload
		offset := 4
		if flags&0x01 != 0 && len(data) >= offset+4 {
			offset += 4 // skip sequence number
		}
		if len(data) < offset+4 {
			continue
		}
		payloadSize := int(binary.BigEndian.Uint32(data[offset : offset+4]))
		offset += 4
		if offset+payloadSize > len(data) {
			continue
		}
		payload := data[offset : offset+payloadSize]

		switch msgType {
		case msgFullServerRes:
			// 识别结果
			var resp struct {
				Result struct {
					Text string `json:"text"`
				} `json:"result"`
				Payload struct {
					Text string `json:"text"`
				} `json:"payload"`
			}
			if err := json.Unmarshal(payload, &resp); err == nil {
				if resp.Result.Text != "" {
					resultText = resp.Result.Text
				}
				if resp.Payload.Text != "" {
					resultText = resp.Payload.Text
				}
			}
			g.Log().Debugf(ctx, "ASR response: %s", string(payload))

		case msgServerError:
			// 错误
			return "", gerror.Newf("ASR 服务端错误: %s", string(payload))

		default:
			g.Log().Debugf(ctx, "ASR unknown message type: 0x%X", msgType)
		}
	}

	g.Log().Infof(ctx, "ASR result: %s", resultText)
	return resultText, nil
}

// buildFrame 构建火山引擎二进制协议帧
// [4 bytes header] [optional 4 bytes sequence] [4 bytes payload_size] [payload]
func buildFrame(msgType, flags, serialization byte, sequence int32, payload []byte) []byte {
	hasSeq := flags&0x01 != 0

	// header(4) + seq(4?) + payload_size(4) + payload
	size := 4 + 4 + len(payload)
	if hasSeq {
		size += 4
	}

	frame := make([]byte, size)
	// Byte 0: protocol_version(高4) | header_size(低4)
	frame[0] = (protocolVersion << 4) | headerSize
	// Byte 1: message_type(高4) | flags(低4)
	frame[1] = (msgType << 4) | flags
	// Byte 2: serialization(高4) | compression(低4)
	frame[2] = (serialization << 4) | compressNone
	// Byte 3: reserved
	frame[3] = 0x00

	offset := 4
	if hasSeq {
		binary.BigEndian.PutUint32(frame[offset:], uint32(sequence))
		offset += 4
	}
	binary.BigEndian.PutUint32(frame[offset:], uint32(len(payload)))
	offset += 4
	copy(frame[offset:], payload)

	return frame
}
