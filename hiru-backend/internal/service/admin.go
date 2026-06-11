// ================================================================================
// Code generated and maintained by GoFrame CLI tool. DO NOT EDIT.
// You can delete these comments if you wish manually maintain this interface file.
// ================================================================================

package service

import (
	"context"
	"hiru-backend/internal/model/entity"

	"github.com/gogf/gf/v2/frame/g"
)

type (
	IAdmin interface {
		Users(ctx context.Context, page int, size int) ([]*entity.Users, int, error)
		UserDetail(ctx context.Context, id int64) (*entity.Users, int, *entity.Memories, error)
		UpdateUserStatus(ctx context.Context, id int64, status int) error
		DeleteUser(ctx context.Context, id int64) error
		Conversations(ctx context.Context, page int, size int, userId int64, keyword string) ([]g.Map, int, error)
		StatsOverview(ctx context.Context) (userCount int, chatCount int, activeToday int, characterCount int, err error)
	}
)

var (
	localAdmin IAdmin
)

func Admin() IAdmin {
	if localAdmin == nil {
		panic("implement not found for interface IAdmin, forgot register?")
	}
	return localAdmin
}

func RegisterAdmin(i IAdmin) {
	localAdmin = i
}
