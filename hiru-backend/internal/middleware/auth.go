package middleware

import (
	"strings"

	"github.com/gogf/gf/v2/frame/g"
	"github.com/gogf/gf/v2/net/ghttp"

	"hiru-backend/internal/dao"
	"hiru-backend/internal/model/do"
	"hiru-backend/internal/service"
)

// MobileAuth 移动端 JWT 认证中间件
func MobileAuth(r *ghttp.Request) {
	token := extractToken(r)
	if token == "" {
		r.Response.WriteStatusExit(401, g.Map{"code": 401, "message": "未登录或登录已过期"})
		return
	}

	// 检查黑名单
	count, err := dao.TokenBlacklist.Ctx(r.Context()).Where(do.TokenBlacklist{Token: token}).Count()
	if err != nil {
		g.Log().Errorf(r.Context(), "检查token黑名单失败: %v", err)
	}
	if count > 0 {
		r.Response.WriteStatusExit(401, g.Map{"code": 401, "message": "登录已失效"})
		return
	}

	claims, err := service.Auth().ParseMobileToken(token)
	if err != nil {
		r.Response.WriteStatusExit(401, g.Map{"code": 401, "message": err.Error()})
		return
	}

	r.SetCtxVar(service.ClaimsCtxKey, claims)
	r.Middleware.Next()
}

// AdminAuth 管理端 JWT 认证中间件
func AdminAuth(r *ghttp.Request) {
	token := extractToken(r)
	if token == "" {
		r.Response.WriteStatusExit(401, g.Map{"code": 401, "message": "未登录或登录已过期"})
		return
	}

	// 检查黑名单
	count, err := dao.TokenBlacklist.Ctx(r.Context()).Where(do.TokenBlacklist{Token: token}).Count()
	if err != nil {
		g.Log().Errorf(r.Context(), "检查token黑名单失败: %v", err)
	}
	if count > 0 {
		r.Response.WriteStatusExit(401, g.Map{"code": 401, "message": "登录已失效"})
		return
	}

	claims, err := service.Auth().ParseAdminToken(token)
	if err != nil {
		r.Response.WriteStatusExit(401, g.Map{"code": 401, "message": err.Error()})
		return
	}

	if claims.Role != "admin" {
		r.Response.WriteStatusExit(403, g.Map{"code": 403, "message": "无管理员权限"})
		return
	}

	r.SetCtxVar(service.ClaimsCtxKey, claims)
	r.Middleware.Next()
}

func extractToken(r *ghttp.Request) string {
	auth := r.Header.Get("Authorization")
	if strings.HasPrefix(auth, "Bearer ") {
		return strings.TrimPrefix(auth, "Bearer ")
	}
	return ""
}
