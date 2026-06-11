package service

import "context"

type UserClaims struct {
	UserId   int64
	Username string
	Role     string
}

type (
	ISystem interface {
		Claims(ctx context.Context) (*UserClaims, error)
		AdminClaims(ctx context.Context) (*UserClaims, error)
		InitDatabase(ctx context.Context) error
	}
)

var localSystem ISystem

func System() ISystem {
	if localSystem == nil {
		panic("implement not found for interface ISystem, forgot register?")
	}
	return localSystem
}

func RegisterSystem(i ISystem) {
	localSystem = i
}
