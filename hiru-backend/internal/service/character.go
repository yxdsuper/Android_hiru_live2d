// ================================================================================
// Code generated and maintained by GoFrame CLI tool. DO NOT EDIT.
// You can delete these comments if you wish manually maintain this interface file.
// ================================================================================

package service

import (
	"context"
	"hiru-backend/internal/model/do"
	"hiru-backend/internal/model/entity"
)

type (
	ICharacter interface {
		PublicList(ctx context.Context) ([]*entity.Characters, error)
		AdminList(ctx context.Context) ([]*entity.Characters, error)
		Create(ctx context.Context, data do.Characters) (int64, error)
		Update(ctx context.Context, id int64, data do.Characters) error
		Delete(ctx context.Context, id int64) error
	}
)

var (
	localCharacter ICharacter
)

func Character() ICharacter {
	if localCharacter == nil {
		panic("implement not found for interface ICharacter, forgot register?")
	}
	return localCharacter
}

func RegisterCharacter(i ICharacter) {
	localCharacter = i
}
