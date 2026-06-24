package auth

import (
	"context"
	"crypto/sha256"
	"fmt"
	"math/rand"
	"sync"
	"time"

	"github.com/gogf/gf/v2/errors/gerror"
	"github.com/gogf/gf/v2/frame/g"
	"github.com/gogf/gf/v2/os/gtime"
	"github.com/golang-jwt/jwt/v5"

	"hiru-backend/internal/dao"
	"hiru-backend/internal/model/do"
	"hiru-backend/internal/model/entity"
	"hiru-backend/internal/service"
)

type sAuth struct {
	codeStore sync.Map // email -> codeInfo
}

type codeInfo struct {
	code      string
	expiresAt time.Time
	sentAt    time.Time
}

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

// === 移动端邮箱验证码登录 ===

func (s *sAuth) SendCode(ctx context.Context, email string) error {
	// 限流：单邮箱 1 分钟 1 次
	if info, ok := s.codeStore.Load(email); ok {
		if ci := info.(*codeInfo); time.Since(ci.sentAt) < time.Minute {
			return gerror.New("发送过于频繁，请1分钟后再试")
		}
	}

	code := fmt.Sprintf("%06d", rand.Intn(1000000))
	s.codeStore.Store(email, &codeInfo{
		code:      code,
		expiresAt: time.Now().Add(5 * time.Minute),
		sentAt:    time.Now(),
	})

	// TODO: 使用 GF gmail 组件发送邮件，当前先日志记录
	g.Log().Infof(ctx, "验证码发送成功: email=%s code=%s", email, code)
	return nil
}

func (s *sAuth) LoginByEmail(ctx context.Context, email, code string) (*entity.Users, string, error) {
	// 校验验证码
	info, ok := s.codeStore.Load(email)
	if !ok {
		return nil, "", gerror.New("请先发送验证码")
	}
	ci := info.(*codeInfo)
	if time.Now().After(ci.expiresAt) {
		s.codeStore.Delete(email)
		return nil, "", gerror.New("验证码已过期")
	}
	if ci.code != code {
		return nil, "", gerror.New("验证码错误")
	}
	s.codeStore.Delete(email)

	// 查找或创建用户
	var user *entity.Users
	err := dao.Users.Ctx(ctx).Where(do.Users{Email: email}).Scan(&user)
	if err != nil {
		return nil, "", gerror.Wrap(err, "查询用户失败")
	}
	if user == nil {
		// 自动注册
		id, err := dao.Users.Ctx(ctx).Data(do.Users{
			Email:        email,
			Username:     email,
			PasswordHash: "", // 邮箱验证码登录无密码
			Role:         "user",
			Status:       1,
		}).InsertAndGetId()
		if err != nil {
			return nil, "", gerror.Wrap(err, "创建用户失败")
		}
		err = dao.Users.Ctx(ctx).Where(do.Users{Id: id}).Scan(&user)
		if err != nil {
			return nil, "", gerror.Wrap(err, "查询新用户失败")
		}
	}
	if user.Status != 1 {
		return nil, "", gerror.New("账号已被禁用")
	}

	_, _ = dao.Users.Ctx(ctx).Where(do.Users{Id: user.Id}).Data(do.Users{LastLoginAt: gtime.Now()}).Update()

	token, err := s.makeMobileToken(int64(user.Id), user.Email, user.Role)
	if err != nil {
		return nil, "", err
	}
	return user, token, nil
}

// === 管理端登录（保留兼容） ===

func (s *sAuth) LoginAdmin(ctx context.Context, username, password string) (string, *entity.Users, error) {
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
	if user.Role != "admin" {
		return "", nil, gerror.New("无管理员权限")
	}
	_, _ = dao.Users.Ctx(ctx).Where(do.Users{Id: user.Id}).Data(do.Users{LastLoginAt: gtime.Now()}).Update()

	token, err := s.makeAdminToken(int64(user.Id), user.Username, user.Role)
	if err != nil {
		return "", nil, err
	}
	return token, user, nil
}

// === JWT 签发 ===

func (s *sAuth) makeMobileToken(userId int64, email, role string) (string, error) {
	return s.makeToken(userId, email, role, "mobile", "jwt.mobile.secret", "jwt.mobile.expireHours")
}

func (s *sAuth) makeAdminToken(userId int64, username, role string) (string, error) {
	return s.makeToken(userId, username, role, "admin", "jwt.admin.secret", "jwt.admin.expireHours")
}

func (s *sAuth) makeToken(userId int64, subject, role, audience, secretKey, expireKey string) (string, error) {
	ctx := context.Background()
	secret := g.Cfg().MustGet(ctx, secretKey).String()
	if secret == "" {
		return "", gerror.New("JWT 密钥未配置")
	}
	expireHours := g.Cfg().MustGet(ctx, expireKey).Int()
	if expireHours <= 0 {
		expireHours = 2
	}

	now := time.Now()
	claims := jwt.MapClaims{
		"userId":  userId,
		"subject": subject,
		"role":    role,
		"aud":     audience,
		"iss":     "hiru-backend",
		"iat":     now.Unix(),
		"exp":     now.Add(time.Duration(expireHours) * time.Hour).Unix(),
	}
	token := jwt.NewWithClaims(jwt.SigningMethodHS256, claims)
	return token.SignedString([]byte(secret))
}

// === JWT 解析 ===

func (s *sAuth) ParseMobileToken(tokenStr string) (*service.UserClaims, error) {
	return s.parseToken(tokenStr, "mobile", "jwt.mobile.secret")
}

func (s *sAuth) ParseAdminToken(tokenStr string) (*service.UserClaims, error) {
	return s.parseToken(tokenStr, "admin", "jwt.admin.secret")
}

func (s *sAuth) parseToken(tokenStr, expectedAud, secretKey string) (*service.UserClaims, error) {
	secret := g.Cfg().MustGet(context.Background(), secretKey).String()
	if secret == "" {
		return nil, gerror.New("JWT 密钥未配置")
	}

	token, err := jwt.Parse(tokenStr, func(token *jwt.Token) (interface{}, error) {
		if _, ok := token.Method.(*jwt.SigningMethodHMAC); !ok {
			return nil, gerror.New("token 签名算法错误")
		}
		return []byte(secret), nil
	})
	if err != nil {
		return nil, gerror.Wrap(err, "token 无效或已过期")
	}

	claims, ok := token.Claims.(jwt.MapClaims)
	if !ok || !token.Valid {
		return nil, gerror.New("token 无效")
	}

	aud, ok := claims["aud"].(string)
	if !ok || aud != expectedAud {
		return nil, gerror.New("token 受众不匹配")
	}

	userIdFloat, ok := claims["userId"].(float64)
	if !ok {
		return nil, gerror.New("token 缺少 userId")
	}
	subject, _ := claims["subject"].(string)
	role, _ := claims["role"].(string)

	return &service.UserClaims{
		UserId:   int64(userIdFloat),
		Email:    subject,
		Role:     role,
		Audience: aud,
	}, nil
}

// === 登出（拉黑 JWT） ===

func (s *sAuth) Logout(ctx context.Context, token string) error {
	// 将 token 写入黑名单表
	_, err := dao.TokenBlacklist.Ctx(ctx).Data(do.TokenBlacklist{
		Token:     token,
		ExpiredAt: gtime.Now().Add(4 * time.Hour),
	}).Insert()
	return err
}
