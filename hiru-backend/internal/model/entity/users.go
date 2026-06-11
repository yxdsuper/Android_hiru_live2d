// =================================================================================
// Code generated and maintained by GoFrame CLI tool. DO NOT EDIT.
// =================================================================================

package entity

import (
	"github.com/gogf/gf/v2/os/gtime"
)

// Users is the golang structure for table users.
type Users struct {
	Id           int         `json:"id"            orm:"id"            description:""` //
	Username     string      `json:"username"      orm:"username"      description:""` //
	Email        string      `json:"email"         orm:"email"         description:""` //
	PasswordHash string      `json:"password_hash" orm:"password_hash" description:""` //
	Role         string      `json:"role"          orm:"role"          description:""` //
	Status       int         `json:"status"        orm:"status"        description:""` //
	LastLoginAt  *gtime.Time `json:"last_login_at" orm:"last_login_at" description:""` //
	CreatedAt    *gtime.Time `json:"created_at"    orm:"created_at"    description:""` //
	UpdatedAt    *gtime.Time `json:"updated_at"    orm:"updated_at"    description:""` //
	DeletedAt    *gtime.Time `json:"deleted_at"    orm:"deleted_at"    description:""` //
}
