package service

import "context"

// LLM 消息
type LlmMessage struct {
	Role    string `json:"role"` // system/user/assistant
	Content string `json:"content"`
}

// LLM 响应（结构化 JSON）
type LlmResponse struct {
	ReplyText       string  `json:"reply_text"`
	Emotion         string  `json:"emotion"`          // funny/sad/happy/surprise/thinking
	Intensity       float64 `json:"intensity"`        // 0.1-1.0
	EmotionDuration int     `json:"emotion_duration"` // 毫秒
	RawText         string  `json:"-"`                // 原始文本（解析失败时兜底）
}

type (
	ILlm interface {
		// Chat 调用 LLM 推理（非流式，用于闲置搭讪等场景）
		Chat(ctx context.Context, messages []LlmMessage, memory string) (*LlmResponse, error)

		// ChatStream 流式调用 LLM。
		// onEmotion 在解析出情绪标签时立即回调一次（可提前切表情）；
		// onSentence 在 reply_text 产生一个完整句子时回调。
		// 返回最终解析的完整响应（含 emotion）。
		ChatStream(ctx context.Context, messages []LlmMessage, memory string, onEmotion func(emotion string), onSentence func(sentence string)) (*LlmResponse, error)
	}
)

var localLlm ILlm

func Llm() ILlm {
	if localLlm == nil {
		panic("implement not found for interface ILlm, forgot register?")
	}
	return localLlm
}

func RegisterLlm(i ILlm) {
	localLlm = i
}
