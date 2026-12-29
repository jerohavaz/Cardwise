package avatar

import (
	"path"

	"github.com/google/uuid"
)

func URL(userID uuid.UUID, key *string) *string {
	if key == nil {
		return nil
	}
	url := "/v1/users/" + userID.String() + "/avatar/" + path.Base(*key)
	return &url
}
