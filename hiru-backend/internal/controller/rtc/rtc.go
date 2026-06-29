package rtc

import (
	"context"
	"fmt"

	v1 "hiru-backend/api/rtc/v1"
	"hiru-backend/internal/service"
)

type ControllerV1 struct{}

func NewV1() *ControllerV1 {
	return &ControllerV1{}
}

// RtcToken 获取 LiveKit 连接 Token，并让后端 AI 加入房间
func (c *ControllerV1) RtcToken(ctx context.Context, req *v1.RtcTokenReq) (res *v1.RtcTokenRes, err error) {
	claims, err := service.GetClaimsFromCtx(ctx)
	if err != nil {
		return nil, err
	}

	identity := fmt.Sprintf("user-%d", claims.UserId)
	userId := fmt.Sprintf("%d", claims.UserId)

	// 生成客户端连接 Token
	token, url, err := service.Rtc().GenerateToken(ctx, identity, req.RoomName)
	if err != nil {
		return nil, err
	}

	// 后端作为 AI 参与者加入同一房间（失败不阻断，App 可重试）
	if joinErr := service.Rtc().JoinRoom(ctx, userId); joinErr != nil {
		// 仅记录，不影响 token 返回
		_ = joinErr
	}

	return &v1.RtcTokenRes{Token: token, URL: url}, nil
}
