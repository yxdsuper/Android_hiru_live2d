package v1

import "github.com/gogf/gf/v2/frame/g"

// RtcTokenReq 获取 LiveKit 连接 Token 请求
type RtcTokenReq struct {
	g.Meta   `path:"/rtc/token" method:"post" tags:"RTC" summary:"获取 LiveKit 连接 Token"`
	RoomName string `json:"room_name" v:"required#房间名称不能为空"`
}

// RtcTokenRes Token 响应
type RtcTokenRes struct {
	Token string `json:"token" dc:"LiveKit JWT Token"`
	URL   string `json:"url" dc:"LiveKit 服务器地址"`
}
