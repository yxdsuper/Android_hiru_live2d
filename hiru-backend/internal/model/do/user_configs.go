// =================================================================================
// Code generated and maintained by GoFrame CLI tool. DO NOT EDIT.
// =================================================================================

package do

import (
	"github.com/gogf/gf/v2/frame/g"
	"github.com/gogf/gf/v2/os/gtime"
)

// UserConfigs is the golang structure of table user_configs for DAO operations like Where/Data.
type UserConfigs struct {
	g.Meta         `orm:"table:user_configs, do:true"`
	Id             interface{} //
	UserId         interface{} //
	AiBaseUrl      interface{} //
	AiApiKey       interface{} //
	AiModel        interface{} //
	AiTimeoutMs    interface{} //
	AiSystemPrompt interface{} //
	AsrEngine      interface{} //
	AsrAppId       interface{} //
	AsrToken       interface{} //
	AsrAddress     interface{} //
	AsrUri         interface{} //
	AsrResourceId  interface{} //
	TtsAppId       interface{} //
	TtsToken       interface{} //
	TtsAddress     interface{} //
	TtsUri         interface{} //
	TtsResourceId  interface{} //
	CreatedAt      *gtime.Time //
	UpdatedAt      *gtime.Time //
}
