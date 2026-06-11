package service

import (
	"context"
	"strings"

	"github.com/gogf/gf/v2/errors/gerror"
	"github.com/gogf/gf/v2/net/ghttp"
)

func Claims(ctx context.Context) (*UserClaims, error) {
	r := ghttp.RequestFromCtx(ctx)
	if r == nil {
		return nil, gerror.New("请求上下文不存在")
	}
	auth := r.Header.Get("Authorization")
	if !strings.HasPrefix(auth, "Bearer ") {
		return nil, gerror.New("未登录或登录已过期")
	}
	return Auth.ParseToken(strings.TrimPrefix(auth, "Bearer "))
}

func AdminClaims(ctx context.Context) (*UserClaims, error) {
	claims, err := Claims(ctx)
	if err != nil {
		return nil, err
	}
	if claims.Role != "admin" {
		return nil, gerror.New("无管理员权限")
	}
	return claims, nil
}
