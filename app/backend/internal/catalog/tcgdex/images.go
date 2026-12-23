package tcgdex

import (
	"context"
	"fmt"
	"net/url"
)

func (c *Client) Image(ctx context.Context, source string) ([]byte, error) {
	u, err := url.Parse(source)
	if err != nil || u.Scheme != "https" || u.Host != "assets.tcgdex.net" || u.User != nil {
		return nil, fmt.Errorf("invalid upstream asset URL")
	}
	data, err := c.fetch(ctx, source, 16<<20)
	if err != nil {
		return nil, err
	}
	if len(data) < 12 || string(data[:4]) != "RIFF" || string(data[8:12]) != "WEBP" {
		return nil, fmt.Errorf("invalid webp asset")
	}
	return data, nil
}
