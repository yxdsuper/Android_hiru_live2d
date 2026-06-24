package service

import (
	"context"
	"hiru-backend/internal/model/entity"
)

type (
	IAuth interface {
		// 邮箱验证码登录（移动端）
		SendCode(ctx context.Context, email string) error
		LoginByEmail(ctx context.Context, email, code string) (*entity.Users, string, error)

		// 管理端登录（用户名+密码，保留兼容）
		LoginAdmin(ctx context.Context, username, password string) (string, *entity.Users, error)

		// JWT 解析（双密钥隔离）
		ParseMobileToken(token string) (*UserClaims, error)
		ParseAdminToken(token string) (*UserClaims, error)

		// 登出（拉黑 JWT）
		Logout(ctx context.Context, token string) error
	}
)

var (
	localAuth IAuth
)

func Auth() IAuth {
	if localAuth == nil {
		panic("implement not found for interface IAuth, forgot register?")
	}
	return localAuth
}

func RegisterAuth(i IAuth) {
	localAuth = i
}
