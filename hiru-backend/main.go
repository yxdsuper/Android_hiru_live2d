package main

import (
	_ "hiru-backend/internal/packed"

	_ "hiru-backend/internal/logic"

	"github.com/gogf/gf/v2/os/gctx"

	"hiru-backend/internal/cmd"
)

func main() {
	cmd.Main.Run(gctx.GetInitCtx())
}
