package service

import "errors"

var (
	ErrNotFound           = errors.New("catalog resource not found")
	ErrSyncRunning        = errors.New("catalog synchronization already running")
	ErrStorageUnavailable = errors.New("catalog storage unavailable")
	ErrSourceUnavailable  = errors.New("catalog source temporarily unavailable")
)
