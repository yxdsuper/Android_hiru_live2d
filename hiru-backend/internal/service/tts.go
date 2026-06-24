package service

import "context"

type (
	ITts interface {
		// Synthesize 文本转语音，返回 PCM 16k 音频数据
		// emotion 可选，用于情感化合成
		Synthesize(ctx context.Context, text, emotion string) ([]byte, error)
	}
)

var localTts ITts

func Tts() ITts {
	if localTts == nil {
		panic("implement not found for interface ITts, forgot register?")
	}
	return localTts
}

func RegisterTts(i ITts) {
	localTts = i
}
