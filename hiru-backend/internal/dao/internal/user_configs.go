// ==========================================================================
// Code generated and maintained by GoFrame CLI tool. DO NOT EDIT.
// ==========================================================================

package internal

import (
	"context"

	"github.com/gogf/gf/v2/database/gdb"
	"github.com/gogf/gf/v2/frame/g"
)

// UserConfigsDao is the data access object for the table user_configs.
type UserConfigsDao struct {
	table    string             // table is the underlying table name of the DAO.
	group    string             // group is the database configuration group name of the current DAO.
	columns  UserConfigsColumns // columns contains all the column names of Table for convenient usage.
	handlers []gdb.ModelHandler // handlers for customized model modification.
}

// UserConfigsColumns defines and stores column names for the table user_configs.
type UserConfigsColumns struct {
	Id             string //
	UserId         string //
	AiBaseUrl      string //
	AiApiKey       string //
	AiModel        string //
	AiTimeoutMs    string //
	AiSystemPrompt string //
	AsrEngine      string //
	AsrAppId       string //
	AsrToken       string //
	AsrAddress     string //
	AsrUri         string //
	AsrResourceId  string //
	TtsAppId       string //
	TtsToken       string //
	TtsAddress     string //
	TtsUri         string //
	TtsResourceId  string //
	CreatedAt      string //
	UpdatedAt      string //
}

// userConfigsColumns holds the columns for the table user_configs.
var userConfigsColumns = UserConfigsColumns{
	Id:             "id",
	UserId:         "user_id",
	AiBaseUrl:      "ai_base_url",
	AiApiKey:       "ai_api_key",
	AiModel:        "ai_model",
	AiTimeoutMs:    "ai_timeout_ms",
	AiSystemPrompt: "ai_system_prompt",
	AsrEngine:      "asr_engine",
	AsrAppId:       "asr_app_id",
	AsrToken:       "asr_token",
	AsrAddress:     "asr_address",
	AsrUri:         "asr_uri",
	AsrResourceId:  "asr_resource_id",
	TtsAppId:       "tts_app_id",
	TtsToken:       "tts_token",
	TtsAddress:     "tts_address",
	TtsUri:         "tts_uri",
	TtsResourceId:  "tts_resource_id",
	CreatedAt:      "created_at",
	UpdatedAt:      "updated_at",
}

// NewUserConfigsDao creates and returns a new DAO object for table data access.
func NewUserConfigsDao(handlers ...gdb.ModelHandler) *UserConfigsDao {
	return &UserConfigsDao{
		group:    "default",
		table:    "user_configs",
		columns:  userConfigsColumns,
		handlers: handlers,
	}
}

// DB retrieves and returns the underlying raw database management object of the current DAO.
func (dao *UserConfigsDao) DB() gdb.DB {
	return g.DB(dao.group)
}

// Table returns the table name of the current DAO.
func (dao *UserConfigsDao) Table() string {
	return dao.table
}

// Columns returns all column names of the current DAO.
func (dao *UserConfigsDao) Columns() UserConfigsColumns {
	return dao.columns
}

// Group returns the database configuration group name of the current DAO.
func (dao *UserConfigsDao) Group() string {
	return dao.group
}

// Ctx creates and returns a Model for the current DAO. It automatically sets the context for the current operation.
func (dao *UserConfigsDao) Ctx(ctx context.Context) *gdb.Model {
	model := dao.DB().Model(dao.table)
	for _, handler := range dao.handlers {
		model = handler(model)
	}
	return model.Safe().Ctx(ctx)
}

// Transaction wraps the transaction logic using function f.
// It rolls back the transaction and returns the error if function f returns a non-nil error.
// It commits the transaction and returns nil if function f returns nil.
//
// Note: Do not commit or roll back the transaction in function f,
// as it is automatically handled by this function.
func (dao *UserConfigsDao) Transaction(ctx context.Context, f func(ctx context.Context, tx gdb.TX) error) (err error) {
	return dao.Ctx(ctx).Transaction(ctx, f)
}
