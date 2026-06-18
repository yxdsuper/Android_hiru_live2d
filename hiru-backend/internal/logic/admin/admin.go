package admin

import (
	"context"
	"fmt"
	"strings"

	"github.com/gogf/gf/v2/errors/gerror"
	"github.com/gogf/gf/v2/frame/g"

	"hiru-backend/internal/dao"
	"hiru-backend/internal/model/do"
	"hiru-backend/internal/model/entity"
	"hiru-backend/internal/service"
)

type sAdmin struct{}

func New() *sAdmin {
	return &sAdmin{}
}

func init() {
	service.RegisterAdmin(New())
}

func (s *sAdmin) Users(ctx context.Context, page, size int) ([]*entity.Users, int, error) {
	if _, err := service.System().AdminClaims(ctx); err != nil {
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

func (s *sAdmin) UserDetail(ctx context.Context, id int64) (*entity.Users, int, *entity.Memories, error) {
	if _, err := service.System().AdminClaims(ctx); err != nil {
		return nil, 0, nil, err
	}
	var user *entity.Users
	if err := dao.Users.Ctx(ctx).Where(do.Users{Id: id}).Scan(&user); err != nil {
		return nil, 0, nil, err
	}
	if user == nil {
		return nil, 0, nil, gerror.New("用户不存在")
	}
	chatCount, err := dao.ChatMessages.Ctx(ctx).Where(do.ChatMessages{UserId: id}).Count()
	if err != nil {
		return nil, 0, nil, err
	}
	var memory *entity.Memories
	if err = dao.Memories.Ctx(ctx).Where(do.Memories{UserId: id}).Scan(&memory); err != nil {
		return nil, 0, nil, err
	}
	return user, chatCount, memory, nil
}

func (s *sAdmin) UpdateUserStatus(ctx context.Context, id int64, status int) error {
	if _, err := service.System().AdminClaims(ctx); err != nil {
		return err
	}
	_, err := dao.Users.Ctx(ctx).Where(do.Users{Id: id}).Data(do.Users{Status: status}).Update()
	return err
}

func (s *sAdmin) DeleteUser(ctx context.Context, id int64) error {
	claims, err := service.System().AdminClaims(ctx)
	if err != nil {
		return err
	}
	if claims.UserId == id {
		return gerror.New("不能删除当前登录管理员")
	}
	_, err = dao.Users.Ctx(ctx).Where(do.Users{Id: id}).Delete()
	return err
}

func (s *sAdmin) Conversations(ctx context.Context, page, size int, userId int64, keyword string) ([]g.Map, int, error) {
	if _, err := service.System().AdminClaims(ctx); err != nil {
		return nil, 0, err
	}
	if page < 1 {
		page = 1
	}
	if size < 1 || size > 100 {
		size = 20
	}
	keyword = strings.TrimSpace(keyword)

	countModel := dao.ChatMessages.Ctx(ctx).As("m").LeftJoin("users u", "u.id=m.user_id")
	listModel := dao.ChatMessages.Ctx(ctx).
		As("m").LeftJoin("users u", "u.id=m.user_id").
		Fields("m.id,m.user_id,u.username,m.role,m.content,m.emotion,m.action,m.created_at")
	if userId > 0 {
		countModel = countModel.Where("m.user_id", userId)
		listModel = listModel.Where("m.user_id", userId)
	}
	if keyword != "" {
		escaped := strings.NewReplacer("%", "\\%", "_", "\\_").Replace(keyword)
		like := fmt.Sprintf("%%%s%%", escaped)
		countModel = countModel.WhereLike("m.content", like)
		listModel = listModel.WhereLike("m.content", like)
	}

	total, err := countModel.Count()
	if err != nil {
		return nil, 0, err
	}
	var list []g.Map
	err = listModel.OrderDesc("m.id").Limit((page-1)*size, size).Scan(&list)
	return list, total, err
}

func (s *sAdmin) StatsOverview(ctx context.Context) (userCount, chatCount, activeToday, characterCount int, err error) {
	if _, err = service.System().AdminClaims(ctx); err != nil {
		return
	}
	if userCount, err = dao.Users.Ctx(ctx).Count(); err != nil {
		return
	}
	if chatCount, err = dao.ChatMessages.Ctx(ctx).Count(); err != nil {
		return
	}
	activeValue, err := dao.ChatMessages.Ctx(ctx).
		Fields("COUNT(DISTINCT user_id)").
		Where("created_at >= date('now')").
		Value()
	if err != nil {
		return
	}
	activeToday = activeValue.Int()
	characterCount, err = dao.Characters.Ctx(ctx).Count()
	return
}
