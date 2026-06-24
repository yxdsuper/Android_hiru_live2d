package service

import (
	"github.com/gogf/gf/v2/net/ghttp"
)

type (
	// IWs WebSocket 流式对话服务接口
	IWs interface {
		// Chat 处理 WebSocket 长连接对话
		Chat(conn *ghttp.WebSocket) error
	}
)

var (
	localWs IWs
)

func Ws() IWs {
	if localWs == nil {
		panic("implement not found for interface IWs, forgot register?")
	}
	return localWs
}

func RegisterWs(i IWs) {
	localWs = i
}
