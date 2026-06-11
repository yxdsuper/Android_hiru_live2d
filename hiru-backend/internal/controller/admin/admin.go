package admin

import (
	"context"

	"hiru-backend/api/admin/v1"
	"hiru-backend/internal/service"
)

type ControllerV1 struct{}

func NewV1() *ControllerV1 { return &ControllerV1{} }

func (c *ControllerV1) Users(ctx context.Context, req *v1.UsersReq) (*v1.UsersRes, error) {
	list, total, err := service.Admin.Users(ctx, req.Page, req.Size)
	return &v1.UsersRes{List: list, Total: total}, err
}

func (c *ControllerV1) UserDetail(ctx context.Context, req *v1.UserDetailReq) (*v1.UserDetailRes, error) {
	user, chatCount, memory, err := service.Admin.UserDetail(ctx, req.Id)
	return &v1.UserDetailRes{User: user, ChatCount: chatCount, Memory: memory}, err
}

func (c *ControllerV1) UpdateUserStatus(ctx context.Context, req *v1.UpdateUserStatusReq) (*v1.UpdateUserStatusRes, error) {
	return &v1.UpdateUserStatusRes{}, service.Admin.UpdateUserStatus(ctx, req.Id, req.Status)
}

func (c *ControllerV1) DeleteUser(ctx context.Context, req *v1.DeleteUserReq) (*v1.DeleteUserRes, error) {
	return &v1.DeleteUserRes{}, service.Admin.DeleteUser(ctx, req.Id)
}

func (c *ControllerV1) Conversations(ctx context.Context, req *v1.ConversationsReq) (*v1.ConversationsRes, error) {
	list, total, err := service.Admin.Conversations(ctx, req.Page, req.Size, req.UserId, req.Keyword)
	return &v1.ConversationsRes{List: list, Total: total}, err
}

func (c *ControllerV1) StatsOverview(ctx context.Context, req *v1.StatsOverviewReq) (*v1.StatsOverviewRes, error) {
	userCount, chatCount, activeToday, characterCount, err := service.Admin.StatsOverview(ctx)
	return &v1.StatsOverviewRes{UserCount: userCount, ChatCount: chatCount, ActiveToday: activeToday, CharacterCount: characterCount}, err
}
