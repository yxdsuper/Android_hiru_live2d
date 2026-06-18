package system

import (
	"context"
	"os"
	"strings"

	"github.com/gogf/gf/v2/errors/gerror"
	"github.com/gogf/gf/v2/frame/g"
	"github.com/gogf/gf/v2/net/ghttp"

	"hiru-backend/internal/service"
)

type sSystem struct{}

func New() *sSystem {
	return &sSystem{}
}

func init() {
	service.RegisterSystem(New())
}

func (s *sSystem) Claims(ctx context.Context) (*service.UserClaims, error) {
	r := ghttp.RequestFromCtx(ctx)
	if r == nil {
		return nil, gerror.New("请求上下文不存在")
	}
	auth := r.Header.Get("Authorization")
	if !strings.HasPrefix(auth, "Bearer ") {
		return nil, gerror.New("未登录或登录已过期")
	}
	return service.Auth().ParseToken(strings.TrimPrefix(auth, "Bearer "))
}

func (s *sSystem) AdminClaims(ctx context.Context) (*service.UserClaims, error) {
	claims, err := s.Claims(ctx)
	if err != nil {
		return nil, err
	}
	if claims.Role != "admin" {
		return nil, gerror.New("无管理员权限")
	}
	return claims, nil
}

func (s *sSystem) InitDatabase(ctx context.Context) error {
	content, err := os.ReadFile("resource/schema.sql")
	if err != nil {
		return err
	}
	// 按分号分割后逐条执行，避免 Exec 只执行第一条语句
	statements := strings.Split(string(content), ";")
	for _, stmt := range statements {
		stmt = strings.TrimSpace(stmt)
		if stmt == "" {
			continue
		}
		if _, err = g.DB().Exec(ctx, stmt); err != nil {
			return err
		}
	}
	return nil
}
