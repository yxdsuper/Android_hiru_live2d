// =================================================================================
// Code generated and maintained by GoFrame CLI tool. DO NOT EDIT.
// =================================================================================

package entity

import (
	"github.com/gogf/gf/v2/os/gtime"
)

// TokenBlacklist is the golang structure for table token_blacklist.
type TokenBlacklist struct {
	Id        int         `json:"id"         orm:"id"         description:""` //
	Token     string      `json:"token"      orm:"token"      description:""` //
	ExpiredAt *gtime.Time `json:"expired_at" orm:"expired_at" description:""` //
	CreatedAt *gtime.Time `json:"created_at" orm:"created_at" description:""` //
}
