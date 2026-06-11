// =================================================================================
// Code generated and maintained by GoFrame CLI tool. DO NOT EDIT.
// =================================================================================

package entity

import (
	"github.com/gogf/gf/v2/os/gtime"
)

// Characters is the golang structure for table characters.
type Characters struct {
	Id          int         `json:"id"          orm:"id"          description:""` //
	Name        string      `json:"name"        orm:"name"        description:""` //
	Description string      `json:"description" orm:"description" description:""` //
	CoverUrl    string      `json:"cover_url"   orm:"cover_url"   description:""` //
	ModelUrl    string      `json:"model_url"   orm:"model_url"   description:""` //
	Version     string      `json:"version"     orm:"version"     description:""` //
	IsPublic    int         `json:"is_public"   orm:"is_public"   description:""` //
	Status      int         `json:"status"      orm:"status"      description:""` //
	CreatedAt   *gtime.Time `json:"created_at"  orm:"created_at"  description:""` //
	UpdatedAt   *gtime.Time `json:"updated_at"  orm:"updated_at"  description:""` //
	DeletedAt   *gtime.Time `json:"deleted_at"  orm:"deleted_at"  description:""` //
}
