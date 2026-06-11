package v1

import "github.com/gogf/gf/v2/frame/g"

type ListReq struct {
	g.Meta `path:"/api/v1/characters" method:"get" tags:"Character" summary:"公共角色列表"`
}

type ListRes struct {
	List interface{} `json:"list"`
}

type AdminListReq struct {
	g.Meta `path:"/admin/api/characters" method:"get" tags:"AdminCharacter" summary:"角色管理列表"`
}

type AdminListRes struct {
	List interface{} `json:"list"`
}

type CreateReq struct {
	g.Meta      `path:"/admin/api/characters" method:"post" tags:"AdminCharacter" summary:"创建角色"`
	Name        string `json:"name" v:"required#角色名称不能为空"`
	Description string `json:"description"`
	CoverUrl    string `json:"cover_url"`
	ModelUrl    string `json:"model_url" v:"required#模型地址不能为空"`
	Version     string `json:"version" d:"1.0.0"`
	IsPublic    int    `json:"is_public" d:"1"`
	Status      int    `json:"status" d:"1"`
}

type CreateRes struct {
	Id int64 `json:"id"`
}

type UpdateReq struct {
	g.Meta      `path:"/admin/api/characters/{id}" method:"put" tags:"AdminCharacter" summary:"更新角色"`
	Id          int64  `json:"id" in:"path"`
	Name        string `json:"name" v:"required#角色名称不能为空"`
	Description string `json:"description"`
	CoverUrl    string `json:"cover_url"`
	ModelUrl    string `json:"model_url" v:"required#模型地址不能为空"`
	Version     string `json:"version" d:"1.0.0"`
	IsPublic    int    `json:"is_public" d:"1"`
	Status      int    `json:"status" d:"1"`
}

type UpdateRes struct{}

type DeleteReq struct {
	g.Meta `path:"/admin/api/characters/{id}" method:"delete" tags:"AdminCharacter" summary:"删除角色"`
	Id     int64 `json:"id" in:"path"`
}

type DeleteRes struct{}
