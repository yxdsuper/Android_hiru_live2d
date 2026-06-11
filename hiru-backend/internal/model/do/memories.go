// =================================================================================
// Code generated and maintained by GoFrame CLI tool. DO NOT EDIT.
// =================================================================================

package do

import (
	"github.com/gogf/gf/v2/frame/g"
	"github.com/gogf/gf/v2/os/gtime"
)

// Memories is the golang structure of table memories for DAO operations like Where/Data.
type Memories struct {
	g.Meta     `orm:"table:memories, do:true"`
	Id         interface{} //
	UserId     interface{} //
	MemoryText interface{} //
	Summary    interface{} //
	CreatedAt  *gtime.Time //
	UpdatedAt  *gtime.Time //
}
