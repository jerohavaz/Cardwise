package tcgdex

import (
	"context"
	"encoding/json"
	"fmt"
	"net/url"

	"cardwise/backend/internal/catalog/service"
)

type brief struct {
	ID string `json:"id"`
}
type detail struct {
	ID    string  `json:"id"`
	Image string  `json:"image"`
	Cards []brief `json:"cards"`
}

func (c *Client) endpoint(locale, resource, id string) string {
	endpoint := c.base + "/" + url.PathEscape(locale) + "/" + url.PathEscape(resource)
	if id != "" {
		endpoint += "/" + url.PathEscape(id)
	}
	return endpoint
}

func ids(items []brief) ([]string, error) {
	result := make([]string, 0, len(items))
	for _, item := range items {
		if item.ID == "" {
			return nil, fmt.Errorf("empty upstream ID")
		}
		result = append(result, item.ID)
	}
	return result, nil
}

func (c *Client) List(ctx context.Context, locale, resource string) ([]string, error) {
	endpoint := c.endpoint(locale, resource, "")
	// Cardwise catalogs physical cards only. Exclude the entire Pocket series,
	// including future expansions, before fetching individual set/card details.
	switch resource {
	case "series":
		endpoint += "?id=neq:tcgp"
	case "sets":
		endpoint += "?serie.id=neq:tcgp"
	}
	body, err := c.fetch(ctx, endpoint, 32<<20)
	if err != nil {
		return nil, err
	}
	var items []brief
	if err := json.Unmarshal(body, &items); err != nil {
		return nil, fmt.Errorf("decode %s: %w", endpoint, err)
	}
	if len(items) == 0 {
		return nil, fmt.Errorf("empty %s list", resource)
	}
	return ids(items)
}

func (c *Client) Detail(
	ctx context.Context,
	locale, resource, id string,
) (service.Document, error) {
	var doc service.Document
	if id == "" {
		return doc, fmt.Errorf("empty %s ID", resource)
	}
	endpoint := c.endpoint(locale, resource, id)
	body, err := c.fetch(ctx, endpoint, 32<<20)
	if err != nil {
		return doc, err
	}
	var data detail
	if err := json.Unmarshal(body, &data); err != nil {
		return doc, fmt.Errorf("decode %s: %w", endpoint, err)
	}
	if data.ID != id {
		return doc, fmt.Errorf("unexpected %s ID %q, expected %q", resource, data.ID, id)
	}
	doc.ID = data.ID
	doc.Payload = body
	if resource == "cards" && locale != "en" && data.Image == "" {
		// Optional artwork must not trigger a retry loop during metadata import.
		if err := wait(ctx, c.interval); err != nil {
			return doc, err
		}
		english, err := c.http.Get(ctx, c.endpoint("en", resource, id), 32<<20)
		if ctx.Err() != nil {
			return doc, ctx.Err()
		}
		var fallback detail
		if err == nil && json.Unmarshal(english, &fallback) == nil && fallback.ID == id &&
			fallback.Image != "" {
			var fields map[string]json.RawMessage
			if err := json.Unmarshal(body, &fields); err != nil {
				return doc, err
			}
			fields["image"], err = json.Marshal(fallback.Image)
			if err != nil {
				return doc, err
			}
			doc.Payload, err = json.Marshal(fields)
			if err != nil {
				return doc, err
			}
		}
	}
	if resource == "sets" {
		if data.Cards == nil {
			return doc, fmt.Errorf("missing cards for set %s", id)
		}
		doc.CardIDs, err = ids(data.Cards)
		if err != nil {
			return doc, err
		}
	}
	return doc, nil
}
