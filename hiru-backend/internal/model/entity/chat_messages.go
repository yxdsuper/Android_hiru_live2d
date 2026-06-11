// =================================================================================
// Code generated and maintained by GoFrame CLI tool. DO NOT EDIT.
// =================================================================================

package entity

import (
	"github.com/gogf/gf/v2/os/gtime"
)

// ChatMessages is the golang structure for table chat_messages.
type ChatMessages struct {
	Id        int         `json:"id"         orm:"id"         description:""` //
	UserId    int         `json:"user_id"    orm:"user_id"    description:""` //
	Role      string      `json:"role"       orm:"role"       description:""` //
	Content   string      `json:"content"    orm:"content"    description:""` //
	Emotion   string      `json:"emotion"    orm:"emotion"    description:""` //
	Action    string      `json:"action"     orm:"action"     description:""` //
	CreatedAt *gtime.Time `json:"created_at" orm:"created_at" description:""` //
	DeletedAt *gtime.Time `json:"deleted_at" orm:"deleted_at" description:""` //
}
