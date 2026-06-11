// =================================================================================
// Code generated and maintained by GoFrame CLI tool. DO NOT EDIT.
// =================================================================================

package entity

import (
	"github.com/gogf/gf/v2/os/gtime"
)

// UserConfigs is the golang structure for table user_configs.
type UserConfigs struct {
	Id             int         `json:"id"               orm:"id"               description:""` //
	UserId         int         `json:"user_id"          orm:"user_id"          description:""` //
	AiBaseUrl      string      `json:"ai_base_url"      orm:"ai_base_url"      description:""` //
	AiApiKey       string      `json:"ai_api_key"       orm:"ai_api_key"       description:""` //
	AiModel        string      `json:"ai_model"         orm:"ai_model"         description:""` //
	AiTimeoutMs    int         `json:"ai_timeout_ms"    orm:"ai_timeout_ms"    description:""` //
	AiSystemPrompt string      `json:"ai_system_prompt" orm:"ai_system_prompt" description:""` //
	AsrEngine      string      `json:"asr_engine"       orm:"asr_engine"       description:""` //
	AsrAppId       string      `json:"asr_app_id"       orm:"asr_app_id"       description:""` //
	AsrToken       string      `json:"asr_token"        orm:"asr_token"        description:""` //
	AsrAddress     string      `json:"asr_address"      orm:"asr_address"      description:""` //
	AsrUri         string      `json:"asr_uri"          orm:"asr_uri"          description:""` //
	AsrResourceId  string      `json:"asr_resource_id"  orm:"asr_resource_id"  description:""` //
	TtsAppId       string      `json:"tts_app_id"       orm:"tts_app_id"       description:""` //
	TtsToken       string      `json:"tts_token"        orm:"tts_token"        description:""` //
	TtsAddress     string      `json:"tts_address"      orm:"tts_address"      description:""` //
	TtsUri         string      `json:"tts_uri"          orm:"tts_uri"          description:""` //
	TtsResourceId  string      `json:"tts_resource_id"  orm:"tts_resource_id"  description:""` //
	CreatedAt      *gtime.Time `json:"created_at"       orm:"created_at"       description:""` //
	UpdatedAt      *gtime.Time `json:"updated_at"       orm:"updated_at"       description:""` //
}
