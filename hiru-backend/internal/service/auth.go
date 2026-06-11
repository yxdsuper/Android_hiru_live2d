// ================================================================================
// Code generated and maintained by GoFrame CLI tool. DO NOT EDIT.
// You can delete these comments if you wish manually maintain this interface file.
// ================================================================================

package service

import (
	"context"
	"hiru-backend/internal/model/entity"
)

type (
	IAuth interface {
		HashPassword(password string) string
		Register(ctx context.Context, username string, email string, password string) (int64, error)
		Login(ctx context.Context, username string, password string) (string, *entity.Users, error)
		MakeToken(userId int64, username string, role string) string
		ParseToken(token string) (*UserClaims, error)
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
