package service

import "context"

type (
	IAsr interface {
		// Recognize 接收 PCM 音频数据，返回识别文本
		// 调用火山引擎流式 ASR
		Recognize(ctx context.Context, pcmData []byte, sampleRate int) (string, error)
	}
)

var localAsr IAsr

func Asr() IAsr {
	if localAsr == nil {
		panic("implement not found for interface IAsr, forgot register?")
	}
	return localAsr
}

func RegisterAsr(i IAsr) {
	localAsr = i
}
