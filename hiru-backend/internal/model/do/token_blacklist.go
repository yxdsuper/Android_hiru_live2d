// =================================================================================
// Code generated and maintained by GoFrame CLI tool. DO NOT EDIT.
// =================================================================================

package do

import (
	"github.com/gogf/gf/v2/frame/g"
	"github.com/gogf/gf/v2/os/gtime"
)

// TokenBlacklist is the golang structure of table token_blacklist for DAO operations like Where/Data.
type TokenBlacklist struct {
	g.Meta    `orm:"table:token_blacklist, do:true"`
	Id        interface{} //
	Token     interface{} //
	ExpiredAt *gtime.Time //
	CreatedAt *gtime.Time //
}
