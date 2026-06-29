package cmd

import (
	"context"

	_ "github.com/gogf/gf/contrib/drivers/sqlite/v2"
	"github.com/gogf/gf/v2/frame/g"
	"github.com/gogf/gf/v2/net/ghttp"
	"github.com/gogf/gf/v2/os/gcmd"

	_ "hiru-backend/internal/logic/admin"
	_ "hiru-backend/internal/logic/auth"
	_ "hiru-backend/internal/logic/character"
	_ "hiru-backend/internal/logic/rtc"
	_ "hiru-backend/internal/logic/system"
	_ "hiru-backend/internal/logic/ws"

	"hiru-backend/internal/controller/admin"
	"hiru-backend/internal/controller/auth"
	"hiru-backend/internal/controller/character"
	"hiru-backend/internal/controller/hello"
	"hiru-backend/internal/controller/rtc"
	"hiru-backend/internal/controller/ws"
	"hiru-backend/internal/middleware"
	"hiru-backend/internal/service"
)

var (
	Main = gcmd.Command{
		Name:  "main",
		Usage: "main",
		Brief: "start http server",
		Func: func(ctx context.Context, parser *gcmd.Parser) (err error) {
			if err = service.System().InitDatabase(ctx); err != nil {
				return err
			}
			// 初始化 LiveKit RTC（失败仅警告，不阻断启动）
			if err = service.Rtc().Init(ctx); err != nil {
				g.Log().Warning(ctx, "LiveKit RTC init failed:", err)
			}
			s := g.Server()

			s.Group("/", func(group *ghttp.RouterGroup) {
				group.Middleware(ghttp.MiddlewareHandlerResponse)

				// 无需鉴权的接口（API path 已是完整路径）
				group.Bind(
					auth.NewV1().SendCode,    // /api/mobile/auth/send-code
					auth.NewV1().MobileLogin, // /api/mobile/auth/login
					auth.NewV1().AdminLogin,  // /admin/api/auth/login
					hello.NewV1(),
				)

				// 需要移动端 JWT 鉴权的接口
				group.Group("/", func(g *ghttp.RouterGroup) {
					g.Middleware(middleware.MobileAuth)
					g.Bind(
						auth.NewV1().MobileLogout, // /api/mobile/auth/logout
						rtc.NewV1().RtcToken,      // /rtc/token
					)
					// WebSocket 端点（不走 MiddlewareHandlerResponse）
					g.ALL("/api/mobile/ws/chat", ws.NewV1().Chat)
				})

				// 需要管理端 JWT 鉴权的接口
				group.Group("/", func(g *ghttp.RouterGroup) {
					g.Middleware(middleware.AdminAuth)
					g.Bind(
						admin.NewV1(),
						character.NewV1(),
						auth.NewV1().AdminLogout, // /admin/api/auth/logout
					)
				})
			})

			s.Run()
			return nil
		},
	}
)
