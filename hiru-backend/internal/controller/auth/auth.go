package auth

import (
	"context"

	"hiru-backend/api/auth/v1"
	"hiru-backend/internal/service"
)

type ControllerV1 struct{}

func NewV1() *ControllerV1 {
	return &ControllerV1{}
}

func (c *ControllerV1) Register(ctx context.Context, req *v1.RegisterReq) (res *v1.RegisterRes, err error) {
	id, err := service.Auth().Register(ctx, req.Username, req.Email, req.Password)
	if err != nil {
		return nil, err
	}
	return &v1.RegisterRes{Id: id}, nil
}

func (c *ControllerV1) Login(ctx context.Context, req *v1.LoginReq) (res *v1.LoginRes, err error) {
	token, user, err := service.Auth().Login(ctx, req.Username, req.Password)
	if err != nil {
		return nil, err
	}
	return &v1.LoginRes{Token: token, User: user}, nil
}

func (c *ControllerV1) Logout(ctx context.Context, req *v1.LogoutReq) (res *v1.LogoutRes, err error) {
	return &v1.LogoutRes{}, nil
}
