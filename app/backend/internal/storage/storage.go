// Package storage defines errors shared by object storage implementations.
package storage

import "errors"

var ErrNotFound = errors.New("storage object not found")
