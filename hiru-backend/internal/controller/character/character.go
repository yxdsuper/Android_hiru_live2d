package character

import (
	"context"

	"hiru-backend/api/character/v1"
	"hiru-backend/internal/model/do"
	"hiru-backend/internal/service"
)

type ControllerV1 struct{}

func NewV1() *ControllerV1 { return &ControllerV1{} }

func (c *ControllerV1) List(ctx context.Context, req *v1.ListReq) (*v1.ListRes, error) {
	list, err := service.Character().PublicList(ctx)
	return &v1.ListRes{List: list}, err
}

func (c *ControllerV1) AdminList(ctx context.Context, req *v1.AdminListReq) (*v1.AdminListRes, error) {
	list, err := service.Character().AdminList(ctx)
	return &v1.AdminListRes{List: list}, err
}

func (c *ControllerV1) Create(ctx context.Context, req *v1.CreateReq) (*v1.CreateRes, error) {
	id, err := service.Character().Create(ctx, do.Characters{
		Name:        req.Name,
		Description: req.Description,
		CoverUrl:    req.CoverUrl,
		ModelUrl:    req.ModelUrl,
		Version:     req.Version,
		IsPublic:    req.IsPublic,
		Status:      req.Status,
	})
	return &v1.CreateRes{Id: id}, err
}

func (c *ControllerV1) Update(ctx context.Context, req *v1.UpdateReq) (*v1.UpdateRes, error) {
	err := service.Character().Update(ctx, req.Id, do.Characters{
		Name:        req.Name,
		Description: req.Description,
		CoverUrl:    req.CoverUrl,
		ModelUrl:    req.ModelUrl,
		Version:     req.Version,
		IsPublic:    req.IsPublic,
		Status:      req.Status,
	})
	return &v1.UpdateRes{}, err
}

func (c *ControllerV1) Delete(ctx context.Context, req *v1.DeleteReq) (*v1.DeleteRes, error) {
	return &v1.DeleteRes{}, service.Character().Delete(ctx, req.Id)
}
