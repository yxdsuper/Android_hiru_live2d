package character

import (
	"context"

	"hiru-backend/internal/dao"
	"hiru-backend/internal/model/do"
	"hiru-backend/internal/model/entity"
	"hiru-backend/internal/service"
)

type sCharacter struct{}

func New() *sCharacter {
	return &sCharacter{}
}

func init() {
	service.RegisterCharacter(New())
}

func (s *sCharacter) PublicList(ctx context.Context) ([]*entity.Characters, error) {
	var list []*entity.Characters
	err := dao.Characters.Ctx(ctx).Where(do.Characters{IsPublic: 1, Status: 1}).OrderDesc(dao.Characters.Columns().Id).Scan(&list)
	return list, err
}

func (s *sCharacter) AdminList(ctx context.Context) ([]*entity.Characters, error) {
	if _, err := service.System().AdminClaims(ctx); err != nil {
		return nil, err
	}
	var list []*entity.Characters
	err := dao.Characters.Ctx(ctx).OrderDesc(dao.Characters.Columns().Id).Scan(&list)
	return list, err
}

func (s *sCharacter) Create(ctx context.Context, data do.Characters) (int64, error) {
	if _, err := service.System().AdminClaims(ctx); err != nil {
		return 0, err
	}
	return dao.Characters.Ctx(ctx).Data(data).InsertAndGetId()
}

func (s *sCharacter) Update(ctx context.Context, id int64, data do.Characters) error {
	if _, err := service.System().AdminClaims(ctx); err != nil {
		return err
	}
	_, err := dao.Characters.Ctx(ctx).Where(do.Characters{Id: id}).Data(data).Update()
	return err
}

func (s *sCharacter) Delete(ctx context.Context, id int64) error {
	if _, err := service.System().AdminClaims(ctx); err != nil {
		return err
	}
	_, err := dao.Characters.Ctx(ctx).Where(do.Characters{Id: id}).Delete()
	return err
}
