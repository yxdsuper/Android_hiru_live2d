package service

import (
	"context"
	"os"

	"github.com/gogf/gf/v2/frame/g"
)

func InitDatabase(ctx context.Context) error {
	content, err := os.ReadFile("resource/schema.sql")
	if err != nil {
		return err
	}
	_, err = g.DB().Exec(ctx, string(content))
	return err
}
