package system

import (
	"context"
	"os"
	"strings"

	"github.com/gogf/gf/v2/frame/g"

	"hiru-backend/internal/service"
)

type sSystem struct{}

func New() *sSystem {
	return &sSystem{}
}

func init() {
	service.RegisterSystem(New())
}

func (s *sSystem) InitDatabase(ctx context.Context) error {
	content, err := os.ReadFile("resource/schema.sql")
	if err != nil {
		return err
	}
	// 智能分割：尊重 BEGIN...END 块，不按块内分号截断
	statements := splitSQLStatements(string(content))
	for _, stmt := range statements {
		stmt = strings.TrimSpace(stmt)
		if stmt == "" {
			continue
		}
		if _, err = g.DB().Exec(ctx, stmt); err != nil {
			return err
		}
	}
	return nil
}

// splitSQLStatements 按分号分割 SQL，但跳过 BEGIN...END 块内的分号
func splitSQLStatements(sql string) []string {
	var statements []string
	var buf strings.Builder
	inBeginEnd := false

	lines := strings.Split(sql, "\n")
	for _, line := range lines {
		trimmed := strings.TrimSpace(line)
		upper := strings.ToUpper(trimmed)

		if strings.HasPrefix(upper, "BEGIN") {
			inBeginEnd = true
		}

		buf.WriteString(line)
		buf.WriteString("\n")

		if inBeginEnd {
			if upper == "END;" || upper == "END" {
				inBeginEnd = false
				if upper == "END;" {
					statements = append(statements, buf.String())
					buf.Reset()
				}
			}
		} else {
			if strings.HasSuffix(trimmed, ";") {
				statements = append(statements, buf.String())
				buf.Reset()
			}
		}
	}
	if buf.Len() > 0 {
		rest := strings.TrimSpace(buf.String())
		if rest != "" {
			statements = append(statements, buf.String())
		}
	}
	return statements
}
