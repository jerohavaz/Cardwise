package main

import (
	"context"
	"errors"
	"fmt"
	"log"
	"os"
	"os/signal"
	"syscall"
)

func main() {
	if err := run(os.Args[1:]); err != nil {
		log.Fatal(err)
	}
}

const usage = "usage: cardwise <serve|migrate|init|bootstrap|catalog-sync|" +
	"catalog-export|catalog-import|openapi>"

func run(args []string) error {
	if len(args) != 1 {
		return errors.New(usage)
	}
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	switch args[0] {
	case "serve":
		return runServe(ctx)
	case "migrate":
		return runMigrate(ctx)
	case "bootstrap":
		return runCatalog(ctx, false)
	case "catalog-export", "catalog-import":
		return runSnapshot(ctx, args[0] == "catalog-export")
	case "catalog-sync":
		return runCatalog(ctx, true)
	case "init":
		return runInit(ctx)
	case "openapi":
		return runOpenAPI()
	default:
		return fmt.Errorf(
			"unknown command %q; %s", args[0], usage,
		)
	}
}
