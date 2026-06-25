package service

import "context"

type (
	ITts interface {
		// Synthesize 文本转语音，返回 PCM 16k 音频数据
		// emotion 可选，用于情感化合成
		// 单次调用会自建并关闭连接，适用于一次性合成
		Synthesize(ctx context.Context, text, emotion string) ([]byte, error)

		// NewSession 建立一个可复用的 TTS 连接会话
		// 一轮回复内多句共用同一连接，省去每句的握手开销
		NewSession(ctx context.Context) (ITtsSession, error)
	}

	// ITtsSession 可复用的 TTS 会话连接
	ITtsSession interface {
		// Synthesize 在已建立的连接上合成一句文本，返回 PCM 音频
		Synthesize(ctx context.Context, text string) ([]byte, error)
		// Close 关闭连接
		Close()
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
