// ==========================================================================
// Code generated and maintained by GoFrame CLI tool. DO NOT EDIT.
// ==========================================================================

package internal

import (
	"context"

	"github.com/gogf/gf/v2/database/gdb"
	"github.com/gogf/gf/v2/frame/g"
)

// CharactersDao is the data access object for the table characters.
type CharactersDao struct {
	table    string             // table is the underlying table name of the DAO.
	group    string             // group is the database configuration group name of the current DAO.
	columns  CharactersColumns  // columns contains all the column names of Table for convenient usage.
	handlers []gdb.ModelHandler // handlers for customized model modification.
}

// CharactersColumns defines and stores column names for the table characters.
type CharactersColumns struct {
	Id          string //
	Name        string //
	Description string //
	CoverUrl    string //
	ModelUrl    string //
	Version     string //
	IsPublic    string //
	Status      string //
	CreatedAt   string //
	UpdatedAt   string //
	DeletedAt   string //
}

// charactersColumns holds the columns for the table characters.
var charactersColumns = CharactersColumns{
	Id:          "id",
	Name:        "name",
	Description: "description",
	CoverUrl:    "cover_url",
	ModelUrl:    "model_url",
	Version:     "version",
	IsPublic:    "is_public",
	Status:      "status",
	CreatedAt:   "created_at",
	UpdatedAt:   "updated_at",
	DeletedAt:   "deleted_at",
}

// NewCharactersDao creates and returns a new DAO object for table data access.
func NewCharactersDao(handlers ...gdb.ModelHandler) *CharactersDao {
	return &CharactersDao{
		group:    "default",
		table:    "characters",
		columns:  charactersColumns,
		handlers: handlers,
	}
}

// DB retrieves and returns the underlying raw database management object of the current DAO.
func (dao *CharactersDao) DB() gdb.DB {
	return g.DB(dao.group)
}

// Table returns the table name of the current DAO.
func (dao *CharactersDao) Table() string {
	return dao.table
}

// Columns returns all column names of the current DAO.
func (dao *CharactersDao) Columns() CharactersColumns {
	return dao.columns
}

// Group returns the database configuration group name of the current DAO.
func (dao *CharactersDao) Group() string {
	return dao.group
}

// Ctx creates and returns a Model for the current DAO. It automatically sets the context for the current operation.
func (dao *CharactersDao) Ctx(ctx context.Context) *gdb.Model {
	model := dao.DB().Model(dao.table)
	for _, handler := range dao.handlers {
		model = handler(model)
	}
	return model.Safe().Ctx(ctx)
}

// Transaction wraps the transaction logic using function f.
// It rolls back the transaction and returns the error if function f returns a non-nil error.
// It commits the transaction and returns nil if function f returns nil.
//
// Note: Do not commit or roll back the transaction in function f,
// as it is automatically handled by this function.
func (dao *CharactersDao) Transaction(ctx context.Context, f func(ctx context.Context, tx gdb.TX) error) (err error) {
	return dao.Ctx(ctx).Transaction(ctx, f)
}
