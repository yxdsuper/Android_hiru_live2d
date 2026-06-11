// =================================================================================
// Code generated and maintained by GoFrame CLI tool. DO NOT EDIT.
// =================================================================================

package entity

import (
	"github.com/gogf/gf/v2/os/gtime"
)

// Memories is the golang structure for table memories.
type Memories struct {
	Id         int         `json:"id"          orm:"id"          description:""` //
	UserId     int         `json:"user_id"     orm:"user_id"     description:""` //
	MemoryText string      `json:"memory_text" orm:"memory_text" description:""` //
	Summary    string      `json:"summary"     orm:"summary"     description:""` //
	CreatedAt  *gtime.Time `json:"created_at"  orm:"created_at"  description:""` //
	UpdatedAt  *gtime.Time `json:"updated_at"  orm:"updated_at"  description:""` //
}
