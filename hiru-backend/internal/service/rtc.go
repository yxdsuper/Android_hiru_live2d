package service

import "context"

// RtcService RTC 适配层接口
type RtcService interface {
	Init(ctx context.Context) error
	JoinRoom(ctx context.Context, userId string) error
	LeaveRoom(userId string)
	SendDataPacket(userId string, data interface{}) error
	// GenerateToken 生成 LiveKit 连接 Token，返回 token 和服务器地址
	GenerateToken(ctx context.Context, identity, roomName string) (token, url string, err error)
}

var localRtc RtcService

func Rtc() RtcService {
	if localRtc == nil {
		panic("implement not found for interface RtcService, forgot register?")
	}
	return localRtc
}

func RegisterRtc(i RtcService) {
	localRtc = i
}
