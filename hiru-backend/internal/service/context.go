package service

import (
	"context"

	"github.com/gogf/gf/v2/errors/gerror"
)

type UserClaims struct {
	UserId   int64
	Email    string
	Role     string
	Audience string
}

// ClaimsCtxKey 是 context 中存储 UserClaims 的键
const ClaimsCtxKey = "userClaims"

// GetClaimsFromCtx 从 context 获取中间件注入的 UserClaims
func GetClaimsFromCtx(ctx context.Context) (*UserClaims, error) {
	v := ctx.Value(ClaimsCtxKey)
	if v == nil {
		return nil, gerror.New("未登录或登录已过期")
	}
	claims, ok := v.(*UserClaims)
	if !ok {
		return nil, gerror.New("登录信息格式错误")
	}
	return claims, nil
}

type (
	ISystem interface {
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
