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
	_ "hiru-backend/internal/logic/system"

	"hiru-backend/internal/controller/admin"
	"hiru-backend/internal/controller/auth"
	"hiru-backend/internal/controller/character"
	"hiru-backend/internal/controller/hello"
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
			s := g.Server()
			s.Group("/", func(group *ghttp.RouterGroup) {
				group.Middleware(ghttp.MiddlewareHandlerResponse)
				group.Bind(
					hello.NewV1(),
					auth.NewV1(),
					admin.NewV1(),
					character.NewV1(),
				)
			})
			s.Run()
			return nil
		},
	}
)
