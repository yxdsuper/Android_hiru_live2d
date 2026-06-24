package ws

import (
	"github.com/gogf/gf/v2/frame/g"
	"github.com/gogf/gf/v2/net/ghttp"

	"hiru-backend/internal/service"
)

type ControllerV1 struct{}

func NewV1() *ControllerV1 {
	return &ControllerV1{}
}

// Chat WebSocket 对话端点
func (c *ControllerV1) Chat(r *ghttp.Request) {
	conn, err := r.WebSocket()
	if err != nil {
		g.Log().Errorf(r.Context(), "WebSocket upgrade failed: %v", err)
		r.Response.WriteStatusExit(500, g.Map{"code": 500, "message": "WebSocket 升级失败"})
		return
	}

	if err := service.Ws().Chat(conn); err != nil {
		g.Log().Errorf(r.Context(), "WebSocket chat error: %v", err)
	}
}
