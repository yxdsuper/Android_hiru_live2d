package auth

import (
	"context"
	"crypto/sha256"
	"encoding/base64"
	"fmt"
	"strings"
	"time"

	"github.com/gogf/gf/v2/errors/gerror"
	"github.com/gogf/gf/v2/os/gtime"

	"hiru-backend/internal/dao"
	"hiru-backend/internal/model/do"
	"hiru-backend/internal/model/entity"
	"hiru-backend/internal/service"
)

type sAuth struct{}

func New() *sAuth {
	return &sAuth{}
}

func init() {
	service.RegisterAuth(New())
}

func (s *sAuth) HashPassword(password string) string {
	sum := sha256.Sum256([]byte("hiru:" + password))
	return fmt.Sprintf("%x", sum[:])
}

func (s *sAuth) Register(ctx context.Context, username, email, password string) (int64, error) {
	id, err := dao.Users.Ctx(ctx).Data(do.Users{
		Username:     username,
		Email:        email,
		PasswordHash: s.HashPassword(password),
		Role:         "user",
		Status:       1,
	}).InsertAndGetId()
	if err != nil {
		return 0, gerror.Wrap(err, "用户名或邮箱已存在")
	}
	_, _ = dao.Memories.Ctx(ctx).Data(do.Memories{UserId: id}).Insert()
	return id, nil
}

func (s *sAuth) Login(ctx context.Context, username, password string) (string, *entity.Users, error) {
	var user *entity.Users
	err := dao.Users.Ctx(ctx).Where(do.Users{Username: username}).Scan(&user)
	if err != nil {
		return "", nil, gerror.Wrap(err, "登录失败")
	}
	if user == nil || user.PasswordHash != s.HashPassword(password) {
		return "", nil, gerror.New("用户名或密码错误")
	}
	if user.Status != 1 {
		return "", nil, gerror.New("账号已被禁用")
	}
	_, _ = dao.Users.Ctx(ctx).Where(do.Users{Id: user.Id}).Data(do.Users{LastLoginAt: gtime.Now()}).Update()
	return s.MakeToken(int64(user.Id), user.Username, user.Role), user, nil
}

func (s *sAuth) MakeToken(userId int64, username, role string) string {
	payload := fmt.Sprintf("%d:%s:%s:%d", userId, username, role, time.Now().Add(7*24*time.Hour).Unix())
	return base64.URLEncoding.EncodeToString([]byte(payload))
}

func (s *sAuth) ParseToken(token string) (*service.UserClaims, error) {
	token = strings.TrimSpace(token)
	b, err := base64.URLEncoding.DecodeString(token)
	if err != nil {
		return nil, gerror.New("token 无效")
	}
	parts := strings.Split(string(b), ":")
	if len(parts) != 4 {
		return nil, gerror.New("token 无效")
	}
	var (
		userId int64
		exp    int64
	)
	_, _ = fmt.Sscanf(parts[0], "%d", &userId)
	_, _ = fmt.Sscanf(parts[3], "%d", &exp)
	if userId <= 0 || exp < time.Now().Unix() {
		return nil, gerror.New("token 已过期")
	}
	return &service.UserClaims{UserId: userId, Username: parts[1], Role: parts[2]}, nil
}
