package auth

import (
	"context"
	"strings"

	"github.com/gogf/gf/v2/net/ghttp"

	"hiru-backend/api/auth/v1"
	"hiru-backend/internal/service"
)

type ControllerV1 struct{}

func NewV1() *ControllerV1 {
	return &ControllerV1{}
}

// 移动端：发送验证码
func (c *ControllerV1) SendCode(ctx context.Context, req *v1.SendCodeReq) (res *v1.SendCodeRes, err error) {
	err = service.Auth().SendCode(ctx, req.Email)
	return &v1.SendCodeRes{Ok: err == nil}, err
}

// 移动端：邮箱验证码登录
func (c *ControllerV1) MobileLogin(ctx context.Context, req *v1.MobileLoginReq) (res *v1.MobileLoginRes, err error) {
	_, token, err := service.Auth().LoginByEmail(ctx, req.Email, req.Code)
	if err != nil {
		return nil, err
	}
	return &v1.MobileLoginRes{Token: token}, nil
}

// 移动端：登出
func (c *ControllerV1) MobileLogout(ctx context.Context, req *v1.MobileLogoutReq) (res *v1.MobileLogoutRes, err error) {
	r := ghttp.RequestFromCtx(ctx)
	token := strings.TrimPrefix(r.Header.Get("Authorization"), "Bearer ")
	err = service.Auth().Logout(ctx, token)
	return &v1.MobileLogoutRes{}, err
}

// 管理端：登录
func (c *ControllerV1) AdminLogin(ctx context.Context, req *v1.AdminLoginReq) (res *v1.AdminLoginRes, err error) {
	token, user, err := service.Auth().LoginAdmin(ctx, req.Username, req.Password)
	if err != nil {
		return nil, err
	}
	return &v1.AdminLoginRes{Token: token, User: user}, nil
}

// 管理端：登出
func (c *ControllerV1) AdminLogout(ctx context.Context, req *v1.AdminLogoutReq) (res *v1.AdminLogoutRes, err error) {
	r := ghttp.RequestFromCtx(ctx)
	token := strings.TrimPrefix(r.Header.Get("Authorization"), "Bearer ")
	err = service.Auth().Logout(ctx, token)
	return &v1.AdminLogoutRes{}, err
}
