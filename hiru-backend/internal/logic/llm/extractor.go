package llm

import "strings"

// replyExtractor 从流式 LLM 输出中实时解析 "emotion#reply_text" 格式：
//   - '#' 之前是情绪标签，一旦读到 '#' 立即回调 onEmotion（可在说话前提前切表情）
//   - '#' 之后是回复正文，按句子标点切分，每凑齐一句就回调 onSentence
//
// LLM 输出形如：happy#你好呀。今天天气不错！
// 采用流式解析，无需等待完整响应。
type replyExtractor struct {
	onEmotion  func(string)
	onSentence func(string)

	emotionBuf  strings.Builder // '#' 之前的情绪标签
	buf         strings.Builder // 已识别但未成句的正文内容
	emotionDone bool            // 是否已读到 '#' 并确定情绪
}

func newReplyExtractor(onEmotion func(string), onSentence func(string)) *replyExtractor {
	return &replyExtractor{onEmotion: onEmotion, onSentence: onSentence}
}

// feed 喂入增量文本
func (e *replyExtractor) feed(delta string) {
	for _, r := range delta {
		e.consume(r)
	}
}

func (e *replyExtractor) consume(r rune) {
	if !e.emotionDone {
		if r == '#' {
			e.emotionDone = true
			emotion := normalizeEmotion(strings.TrimSpace(e.emotionBuf.String()))
			if e.onEmotion != nil {
				e.onEmotion(emotion)
			}
			return
		}
		e.emotionBuf.WriteRune(r)
		// 防止模型不按格式输出（无 '#'）导致无限累积：超长则视为无情绪标签，
		// 把已累积内容当正文处理
		if e.emotionBuf.Len() > 64 {
			e.emotionDone = true
			if e.onEmotion != nil {
				e.onEmotion("happy")
			}
			for _, rr := range e.emotionBuf.String() {
				e.consumeValue(rr)
			}
		}
		return
	}
	e.consumeValue(r)
}

// consumeValue 处理正文字符并按标点切句
func (e *replyExtractor) consumeValue(r rune) {
	e.buf.WriteRune(r)
	e.tryEmit(r)
}

// tryEmit 遇到切句点则输出一句
// - 强标点（。！？.!?；~～\n）：无条件切句
// - 软标点（，、,：:）：当前累积达到最小字数才切，避免切太碎
func (e *replyExtractor) tryEmit(r rune) {
	const minSoftBreakRunes = 12 // 软标点切句的最小字数

	strong := isStrongEnd(r)
	soft := isSoftEnd(r)
	if !strong && !soft {
		return
	}

	sentence := strings.TrimSpace(e.buf.String())
	if sentence == "" {
		e.buf.Reset()
		return
	}

	if strong {
		e.buf.Reset()
		if e.onSentence != nil {
			e.onSentence(sentence)
		}
		return
	}

	// 软标点：达到最小字数才切
	if soft && len([]rune(sentence)) >= minSoftBreakRunes {
		e.buf.Reset()
		if e.onSentence != nil {
			e.onSentence(sentence)
		}
	}
}

// flush 输出剩余未成句的内容
func (e *replyExtractor) flush() {
	sentence := strings.TrimSpace(e.buf.String())
	e.buf.Reset()
	if sentence != "" && e.onSentence != nil {
		e.onSentence(sentence)
	}
}

// normalizeEmotion 将情绪标签归一化为合法值，非法时回退 happy
func normalizeEmotion(s string) string {
	switch s {
	case "funny", "sad", "happy", "surprise", "thinking":
		return s
	default:
		return "happy"
	}
}

// isStrongEnd 强句末标点，无条件切句
func isStrongEnd(r rune) bool {
	switch r {
	case '。', '！', '？', '.', '!', '?', '\n', '；', ';', '~', '～':
		return true
	}
	return false
}

// isSoftEnd 软停顿标点，达到最小长度才切句
func isSoftEnd(r rune) bool {
	switch r {
	case '，', ',', '、', '：', ':':
		return true
	}
	return false
}
