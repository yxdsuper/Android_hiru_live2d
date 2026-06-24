package llm

import "strings"

// replyTextExtractor 从流式 LLM 输出的 JSON 中实时提取 reply_text 字段值，
// 并按句子标点（。！？.!?\n）切分，每凑齐一句就回调 onSentence。
//
// LLM 输出形如：{"reply_text":"你好呀。今天天气不错！","emotion":"happy",...}
// 该提取器用简单状态机定位 reply_text 的字符串值，避免等待完整 JSON。
type replyTextExtractor struct {
	onSentence func(string)

	buf       strings.Builder // 已识别但未成句的 reply_text 内容
	keyBuf    strings.Builder // 用于匹配 "reply_text" key
	inValue   bool            // 是否处于 reply_text 的值内部
	valueDone bool            // reply_text 值是否已结束
	escaped   bool            // 上一个字符是否为转义符
}

func newReplyTextExtractor(onSentence func(string)) *replyTextExtractor {
	return &replyTextExtractor{onSentence: onSentence}
}

// feed 喂入增量文本
func (e *replyTextExtractor) feed(delta string) {
	if e.valueDone {
		return
	}
	for _, r := range delta {
		e.consume(r)
		if e.valueDone {
			return
		}
	}
}

func (e *replyTextExtractor) consume(r rune) {
	if !e.inValue {
		// 尚未进入 reply_text 值，持续匹配 key
		e.keyBuf.WriteRune(r)
		s := e.keyBuf.String()
		if idx := strings.Index(s, "reply_text"); idx >= 0 {
			// 找到 key，定位其后的冒号和起始引号
			rest := s[idx+len("reply_text"):]
			// 需要遇到 : 和 " 才算进入值
			colon := strings.Index(rest, ":")
			if colon >= 0 {
				afterColon := rest[colon+1:]
				if q := strings.Index(afterColon, "\""); q >= 0 {
					// 进入值，值起始内容是引号后的部分
					e.inValue = true
					e.keyBuf.Reset()
					remain := afterColon[q+1:]
					for _, rr := range remain {
						e.consumeValue(rr)
						if e.valueDone {
							return
						}
					}
				}
			}
		}
		// 防止 keyBuf 无限增长
		if e.keyBuf.Len() > 256 {
			str := e.keyBuf.String()
			e.keyBuf.Reset()
			e.keyBuf.WriteString(str[len(str)-32:])
		}
		return
	}
	e.consumeValue(r)
}

// consumeValue 处理 reply_text 值内部的字符
func (e *replyTextExtractor) consumeValue(r rune) {
	if e.escaped {
		// 处理转义字符
		switch r {
		case 'n':
			e.buf.WriteRune('\n')
		case 't':
			e.buf.WriteRune('\t')
		case '"':
			e.buf.WriteRune('"')
		case '\\':
			e.buf.WriteRune('\\')
		default:
			e.buf.WriteRune(r)
		}
		e.escaped = false
		e.tryEmit(r)
		return
	}

	switch r {
	case '\\':
		e.escaped = true
	case '"':
		// 值结束
		e.valueDone = true
		e.flush()
	default:
		e.buf.WriteRune(r)
		e.tryEmit(r)
	}
}

// tryEmit 遇到切句点则输出一句
// - 强标点（。！？.!?；\n）：无条件切句
// - 软标点（，、,）：当前累积达到最小字数才切，避免切太碎
func (e *replyTextExtractor) tryEmit(r rune) {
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
func (e *replyTextExtractor) flush() {
	sentence := strings.TrimSpace(e.buf.String())
	e.buf.Reset()
	if sentence != "" && e.onSentence != nil {
		e.onSentence(sentence)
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
