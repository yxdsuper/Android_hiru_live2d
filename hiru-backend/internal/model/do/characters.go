// =================================================================================
// Code generated and maintained by GoFrame CLI tool. DO NOT EDIT.
// =================================================================================

package do

import (
	"github.com/gogf/gf/v2/frame/g"
	"github.com/gogf/gf/v2/os/gtime"
)

// Characters is the golang structure of table characters for DAO operations like Where/Data.
type Characters struct {
	g.Meta      `orm:"table:characters, do:true"`
	Id          interface{} //
	Name        interface{} //
	Description interface{} //
	CoverUrl    interface{} //
	ModelUrl    interface{} //
	Version     interface{} //
	IsPublic    interface{} //
	Status      interface{} //
	CreatedAt   *gtime.Time //
	UpdatedAt   *gtime.Time //
	DeletedAt   *gtime.Time //
}
