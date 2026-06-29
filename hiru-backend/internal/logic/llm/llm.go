package llm

import (
	"bufio"
	"context"
	"encoding/json"
	"io"
	"net/http"
	"strings"
	"time"

	"github.com/gogf/gf/v2/errors/gerror"
	"github.com/gogf/gf/v2/frame/g"

	"hiru-backend/internal/service"
)

type sLlm struct{}

func New() *sLlm {
	return &sLlm{}
}

func init() {
	service.RegisterLlm(New())
}

// 全局复用的 HTTP 客户端，启用连接池与 keep-alive，
// 避免每次请求重复 DNS/TCP/TLS 握手（可省约 300-700ms）
var llmHttpClient = &http.Client{
	Timeout: 60 * time.Second,
	Transport: &http.Transport{
		MaxIdleConns:        100,
		MaxIdleConnsPerHost: 10,
		IdleConnTimeout:     90 * time.Second,
		ForceAttemptHTTP2:   true,
	},
}

const systemPrompt = `你是Live2D陪伴数字人，回答简短口语化，控制在500字内。
每次回复都要不同，有创意，避免重复之前说过的内容。
严格按格式输出：先输出情绪标签，再输出#，最后输出回复内容，例如：happy#今天天气真好呀～
情绪标签只能是 funny/sad/happy/surprise/thinking 之一。不要输出任何多余内容、引号或换行。`

// buildChatMessages 构建发送给 LLM 的消息列表
func buildChatMessages(messages []service.LlmMessage, memory string) []map[string]string {
	chatMessages := make([]map[string]string, 0, len(messages)+2)
	chatMessages = append(chatMessages, map[string]string{
		"role":    "system",
		"content": systemPrompt,
	})
	if memory != "" {
		chatMessages = append(chatMessages, map[string]string{
			"role":    "system",
			"content": "以下是之前的对话记忆：" + memory,
		})
	}
	for _, msg := range messages {
		chatMessages = append(chatMessages, map[string]string{
			"role":    msg.Role,
			"content": msg.Content,
		})
	}
	return chatMessages
}

func (s *sLlm) Chat(ctx context.Context, messages []service.LlmMessage, memory string) (*service.LlmResponse, error) {
	cfg := g.Cfg()
	baseUrl := cfg.MustGet(ctx, "llm.baseUrl").String()
	apiKey := cfg.MustGet(ctx, "llm.apiKey").String()
	model := cfg.MustGet(ctx, "llm.model").String()
	maxTokens := cfg.MustGet(ctx, "llm.maxTokens").Int()
	if maxTokens <= 0 {
		maxTokens = 1024
	}

	if baseUrl == "" || apiKey == "" || model == "" {
		return nil, gerror.New("LLM 配置不完整")
	}

	temperature := cfg.MustGet(ctx, "llm.temperature").Float64()
	if temperature <= 0 {
		temperature = 0.9
	}

	reqBody := map[string]interface{}{
		"model":       model,
		"messages":    buildChatMessages(messages, memory),
		"max_tokens":  maxTokens,
		"temperature": temperature,
		"thinking":    map[string]string{"type": "disabled"},
	}
	reqBytes, _ := json.Marshal(reqBody)

	url := strings.TrimSuffix(baseUrl, "/") + "/chat/completions"
	httpReq, err := http.NewRequestWithContext(ctx, "POST", url, strings.NewReader(string(reqBytes)))
	if err != nil {
		return nil, gerror.Wrap(err, "创建LLM请求失败")
	}
	httpReq.Header.Set("Content-Type", "application/json")
	httpReq.Header.Set("Authorization", "Bearer "+apiKey)

	client := &http.Client{Timeout: 30 * time.Second}
	resp, err := client.Do(httpReq)
	if err != nil {
		return nil, gerror.Wrap(err, "LLM请求失败")
	}
	defer resp.Body.Close()

	body, err := io.ReadAll(resp.Body)
	if err != nil {
		return nil, gerror.Wrap(err, "读取LLM响应失败")
	}

	if resp.StatusCode != 200 {
		return nil, gerror.Newf("LLM返回错误 %d: %s", resp.StatusCode, string(body))
	}

	var openaiResp struct {
		Choices []struct {
			Message struct {
				Content string `json:"content"`
			} `json:"message"`
		} `json:"choices"`
	}
	if err := json.Unmarshal(body, &openaiResp); err != nil {
		return nil, gerror.Wrap(err, "解析LLM响应失败")
	}
	if len(openaiResp.Choices) == 0 {
		return nil, gerror.New("LLM返回空结果")
	}

	rawText := openaiResp.Choices[0].Message.Content
	g.Log().Debugf(ctx, "LLM raw response: %s", rawText)

	return parseTaggedResponse(rawText), nil
}

// ChatStream 流式调用 LLM，解析 "emotion#reply_text" 格式：
// 读到情绪标签立即回调 onEmotion，正文按句切分回调 onSentence
func (s *sLlm) ChatStream(ctx context.Context, messages []service.LlmMessage, memory string, onEmotion func(emotion string), onSentence func(sentence string)) (*service.LlmResponse, error) {
	cfg := g.Cfg()
	baseUrl := cfg.MustGet(ctx, "llm.baseUrl").String()
	apiKey := cfg.MustGet(ctx, "llm.apiKey").String()
	model := cfg.MustGet(ctx, "llm.model").String()
	maxTokens := cfg.MustGet(ctx, "llm.maxTokens").Int()
	if maxTokens <= 0 {
		maxTokens = 1024
	}

	if baseUrl == "" || apiKey == "" || model == "" {
		return nil, gerror.New("LLM 配置不完整")
	}

	temperature := cfg.MustGet(ctx, "llm.temperature").Float64()
	if temperature <= 0 {
		temperature = 0.9
	}

	reqBody := map[string]interface{}{
		"model":       model,
		"messages":    buildChatMessages(messages, memory),
		"max_tokens":  maxTokens,
		"temperature": temperature,
		"stream":      true,
		// 关闭思考链：doubao-seed 系列默认开启 thinking，首 token 前会先做长推理，
		// 导致 3-4s 延迟。陪伴对话无需思考，关闭后首字大幅提速。
		"thinking": map[string]string{"type": "disabled"},
	}
	reqBytes, _ := json.Marshal(reqBody)

	url := strings.TrimSuffix(baseUrl, "/") + "/chat/completions"
	httpReq, err := http.NewRequestWithContext(ctx, "POST", url, strings.NewReader(string(reqBytes)))
	if err != nil {
		return nil, gerror.Wrap(err, "创建LLM请求失败")
	}
	httpReq.Header.Set("Content-Type", "application/json")
	httpReq.Header.Set("Authorization", "Bearer "+apiKey)
	httpReq.Header.Set("Accept", "text/event-stream")

	resp, err := llmHttpClient.Do(httpReq)
	if err != nil {
		return nil, gerror.Wrap(err, "LLM请求失败")
	}
	defer resp.Body.Close()

	if resp.StatusCode != 200 {
		body, _ := io.ReadAll(resp.Body)
		return nil, gerror.Newf("LLM返回错误 %d: %s", resp.StatusCode, string(body))
	}

	// 累积完整原始文本
	var rawBuilder strings.Builder
	// 流式解析器：读到情绪立即回调，正文按句切分
	extractor := newReplyExtractor(onEmotion, onSentence)

	streamStart := time.Now()
	firstDelta := true
	reader := bufio.NewReader(resp.Body)
	for {
		line, err := reader.ReadString('\n')
		if len(line) > 0 {
			line = strings.TrimSpace(line)
			if strings.HasPrefix(line, "data:") {
				data := strings.TrimSpace(strings.TrimPrefix(line, "data:"))
				if data == "[DONE]" {
					break
				}
				var chunk struct {
					Choices []struct {
						Delta struct {
							Content string `json:"content"`
						} `json:"delta"`
					} `json:"choices"`
				}
				if json.Unmarshal([]byte(data), &chunk) == nil && len(chunk.Choices) > 0 {
					delta := chunk.Choices[0].Delta.Content
					if delta != "" {
						if firstDelta {
							g.Log().Infof(ctx, "LLM first delta after %v", time.Since(streamStart))
							firstDelta = false
						}
						g.Log().Debugf(ctx, "LLM delta: %s", delta)
						rawBuilder.WriteString(delta)
						extractor.feed(delta)
					}
				}
			}
		}
		if err != nil {
			break
		}
	}

	// 冲刷剩余未成句的文本
	extractor.flush()

	rawText := rawBuilder.String()
	g.Log().Debugf(ctx, "LLM stream raw response: %s", rawText)

	return parseTaggedResponse(rawText), nil
}

// parseTaggedResponse 解析 "emotion#reply_text" 格式为结构化响应
func parseTaggedResponse(rawText string) *service.LlmResponse {
	resp := &service.LlmResponse{
		RawText:         rawText,
		Emotion:         "happy",
		Intensity:       0.8,
		EmotionDuration: 2000,
	}
	clean := strings.TrimSpace(rawText)
	if idx := strings.Index(clean, "#"); idx >= 0 {
		resp.Emotion = normalizeEmotion(strings.TrimSpace(clean[:idx]))
		resp.ReplyText = strings.TrimSpace(clean[idx+1:])
	} else {
		// 无 '#'，整体作为正文
		resp.ReplyText = clean
	}
	return resp
}
