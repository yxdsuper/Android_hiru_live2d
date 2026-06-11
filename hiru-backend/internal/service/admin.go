package service

import (
	"context"
	"fmt"
	"strings"

	"github.com/gogf/gf/v2/errors/gerror"
	"github.com/gogf/gf/v2/frame/g"

	"hiru-backend/internal/dao"
	"hiru-backend/internal/model/do"
	"hiru-backend/internal/model/entity"
)

type AdminService struct{}

var Admin = &AdminService{}

func (s *AdminService) Users(ctx context.Context, page, size int) ([]*entity.Users, int, error) {
	if _, err := AdminClaims(ctx); err != nil {
		return nil, 0, err
	}
	if page < 1 {
		page = 1
	}
	if size < 1 || size > 100 {
		size = 10
	}
	model := dao.Users.Ctx(ctx)
	total, err := model.Count()
	if err != nil {
		return nil, 0, err
	}
	var list []*entity.Users
	err = model.OrderDesc(dao.Users.Columns().Id).Limit((page-1)*size, size).Scan(&list)
	return list, total, err
}

func (s *AdminService) UserDetail(ctx context.Context, id int64) (*entity.Users, int, *entity.Memories, error) {
	if _, err := AdminClaims(ctx); err != nil {
		return nil, 0, nil, err
	}
	var user *entity.Users
	if err := dao.Users.Ctx(ctx).Where(do.Users{Id: id}).Scan(&user); err != nil {
		return nil, 0, nil, err
	}
	if user == nil {
		return nil, 0, nil, gerror.New("用户不存在")
	}
	chatCount, _ := dao.ChatMessages.Ctx(ctx).Where(do.ChatMessages{UserId: id}).Count()
	var memory *entity.Memories
	_ = dao.Memories.Ctx(ctx).Where(do.Memories{UserId: id}).Scan(&memory)
	return user, chatCount, memory, nil
}

func (s *AdminService) UpdateUserStatus(ctx context.Context, id int64, status int) error {
	if _, err := AdminClaims(ctx); err != nil {
		return err
	}
	_, err := dao.Users.Ctx(ctx).Where(do.Users{Id: id}).Data(do.Users{Status: status}).Update()
	return err
}

func (s *AdminService) DeleteUser(ctx context.Context, id int64) error {
	claims, err := AdminClaims(ctx)
	if err != nil {
		return err
	}
	if int64(claims.UserId) == id {
		return gerror.New("不能删除当前登录管理员")
	}
	_, err = dao.Users.Ctx(ctx).Where(do.Users{Id: id}).Delete()
	return err
}

func (s *AdminService) Conversations(ctx context.Context, page, size int, userId int64, keyword string) ([]g.Map, int, error) {
	if _, err := AdminClaims(ctx); err != nil {
		return nil, 0, err
	}
	if page < 1 {
		page = 1
	}
	if size < 1 || size > 100 {
		size = 20
	}
	model := dao.ChatMessages.Ctx(ctx).
		As("m").LeftJoin("users u", "u.id=m.user_id").
		Fields("m.id,m.user_id,u.username,m.role,m.content,m.emotion,m.action,m.created_at").
		Where("m.deleted_at IS NULL")
	if userId > 0 {
		model = model.Where("m.user_id", userId)
	}
	if strings.TrimSpace(keyword) != "" {
		model = model.WhereLike("m.content", fmt.Sprintf("%%%s%%", keyword))
	}
	total, err := model.Count()
	if err != nil {
		return nil, 0, err
	}
	var list []g.Map
	err = model.OrderDesc("m.id").Limit((page-1)*size, size).Scan(&list)
	return list, total, err
}

func (s *AdminService) StatsOverview(ctx context.Context) (userCount, chatCount, activeToday, characterCount int, err error) {
	if _, err = AdminClaims(ctx); err != nil {
		return
	}
	userCount, _ = dao.Users.Ctx(ctx).Count()
	chatCount, _ = dao.ChatMessages.Ctx(ctx).Count()
	activeToday, _ = dao.ChatMessages.Ctx(ctx).Where("created_at >= date('now')").Group(dao.ChatMessages.Columns().UserId).Count()
	characterCount, _ = dao.Characters.Ctx(ctx).Count()
	return
}
