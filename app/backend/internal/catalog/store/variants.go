package store

import (
	"encoding/json"
	"reflect"
	"slices"
	"strings"
)

// Variant observations normalize provider-specific price buckets before persistence.
// A shared product is not proof of a variant-specific price.
type marketPrice struct {
	ProductID *int64       `json:"idProduct"`
	Unit      string       `json:"unit"`
	Updated   *string      `json:"updated"`
	Trend     *json.Number `json:"trend"`
	Avg30     *json.Number `json:"avg30"`
	FoilTrend *json.Number `json:"trend-holo"`
	FoilAvg30 *json.Number `json:"avg30-holo"`
}

type upstreamPricing struct {
	Cardmarket *marketPrice `json:"cardmarket"`
}

type upstreamVariant struct {
	ID         string   `json:"variantId"`
	Type       string   `json:"type"`
	Subtype    string   `json:"subtype"`
	Size       string   `json:"size"`
	Foil       string   `json:"foil"`
	Stamps     []string `json:"stamp"`
	ThirdParty struct {
		Cardmarket *int64 `json:"cardmarket"`
	} `json:"thirdParty"`
	Pricing upstreamPricing `json:"pricing"`
}

type variantObservation struct {
	Key        string       `json:"key"`
	UpstreamID string       `json:"upstream_id"`
	Type       string       `json:"type"`
	Subtype    string       `json:"subtype"`
	Size       string       `json:"size"`
	Foil       string       `json:"foil"`
	Stamps     []string     `json:"stamps"`
	ProductID  *int64       `json:"product_id"`
	PriceKey   string       `json:"price_key"`
	Resolution string       `json:"resolution"`
	Trend      *json.Number `json:"trend"`
	Avg30      *json.Number `json:"avg30"`
	Updated    *string      `json:"updated"`
}

func positive(n *json.Number) *json.Number {
	if n != nil {
		if value, err := n.Float64(); err == nil && value > 0 {
			return n
		}
	}
	return nil
}

func productID(v upstreamVariant) *int64 {
	if v.ThirdParty.Cardmarket != nil {
		return v.ThirdParty.Cardmarket
	}
	if v.Pricing.Cardmarket != nil {
		return v.Pricing.Cardmarket.ProductID
	}
	return nil
}

func sameProduct(a, b *int64) bool {
	return a != nil && b != nil && *a == *b
}

// deduplicateVariants collapses repeated TCGdex IDs before counting marketplace
// peers. A repeated ID is one catalog printing, not a second physical variant.
// Retain a single identity when entries disagree, but do not use its price.
func deduplicateVariants(details []upstreamVariant) ([]upstreamVariant, map[string]bool) {
	unique := make([]upstreamVariant, 0, len(details))
	index := make(map[string]int, len(details))
	conflicts := make(map[string]bool)

	for _, v := range details {
		v.ID = strings.TrimSpace(v.ID)
		v.Type = strings.ToLower(strings.TrimSpace(v.Type))
		if v.ID == "" || v.Type == "" {
			continue
		}

		// Stamp order is not part of the printing identity.
		slices.Sort(v.Stamps)
		v.Stamps = slices.Compact(v.Stamps)

		i, exists := index[v.ID]
		if !exists {
			index[v.ID] = len(unique)
			unique = append(unique, v)
			continue
		}

		current := &unique[i]
		if current.Type != v.Type ||
			current.Subtype != v.Subtype ||
			current.Size != v.Size ||
			current.Foil != v.Foil ||
			!slices.Equal(current.Stamps, v.Stamps) {
			conflicts[v.ID] = true
			continue
		}

		// A missing marketplace ID or price can be filled from a duplicate,
		// but contradictory non-null values must not produce a valuation.
		currentProduct, otherProduct := productID(*current), productID(v)
		if currentProduct != nil && otherProduct != nil &&
			!sameProduct(currentProduct, otherProduct) {
			conflicts[v.ID] = true
			continue
		}
		if current.ThirdParty.Cardmarket == nil {
			current.ThirdParty.Cardmarket = v.ThirdParty.Cardmarket
		}
		switch {
		case current.Pricing.Cardmarket == nil:
			current.Pricing.Cardmarket = v.Pricing.Cardmarket
		case v.Pricing.Cardmarket != nil &&
			!reflect.DeepEqual(current.Pricing.Cardmarket, v.Pricing.Cardmarket):
			conflicts[v.ID] = true
		}
	}

	return unique, conflicts
}

func normalizeVariants(raw json.RawMessage) ([]variantObservation, error) {
	var doc struct {
		Flags   map[string]bool   `json:"variants"`
		Details []upstreamVariant `json:"variants_detailed"`
		Pricing upstreamPricing   `json:"pricing"`
	}
	if err := json.Unmarshal(raw, &doc); err != nil {
		return nil, err
	}
	detailed := len(doc.Details) > 0
	// A legacy flag can establish ownership but not combinations of stamps/editions.
	if !detailed {
		for _, kind := range []string{"normal", "reverse", "holo", "firstEdition", "wPromo"} {
			if doc.Flags[kind] {
				doc.Details = append(doc.Details, upstreamVariant{Type: kind, Pricing: doc.Pricing})
			}
		}
	}

	var conflicts map[string]bool
	if detailed {
		doc.Details, conflicts = deduplicateVariants(doc.Details)
	}

	result := make([]variantObservation, 0, len(doc.Details))
	for _, v := range doc.Details {
		kind := strings.ToLower(strings.TrimSpace(v.Type))
		if kind == "" || (detailed && v.ID == "") {
			continue
		}
		key := "legacy:" + kind
		if detailed {
			key = "tcgdex:" + v.ID
		}
		o := variantObservation{
			Key: key, UpstreamID: v.ID, Type: kind, Subtype: v.Subtype,
			Size: v.Size, Foil: v.Foil, Stamps: v.Stamps,
			ProductID: productID(v), Resolution: "unavailable",
		}

		if conflicts[v.ID] {
			result = append(result, o)
			continue
		}

		p := v.Pricing.Cardmarket
		if p != nil && (p.Unit == "" || p.Unit == "EUR") &&
			(o.ProductID == nil || p.ProductID == nil || sameProduct(o.ProductID, p.ProductID)) {
			// Detailed products with a distinct ID can be standard holographic or
			// reverse printings. Shared products require a separate foil bucket.
			standardPeers, foilPeers, reversePeers, unknownPeers := 0, 0, 0, 0
			for _, other := range doc.Details {
				if detailed && !sameProduct(o.ProductID, productID(other)) {
					continue
				}
				switch strings.ToLower(strings.TrimSpace(other.Type)) {
				case "normal":
					standardPeers++
				case "holo":
					foilPeers++
				case "reverse":
					reversePeers++
				default:
					unknownPeers++
				}
			}
			switch kind {
			case "normal":
				o.PriceKey = "standard"
			case "reverse":
				if !detailed || standardPeers+foilPeers > 0 {
					o.PriceKey = "foil"
				} else if o.ProductID != nil && positive(p.FoilTrend) == nil && positive(p.FoilAvg30) == nil {
					o.PriceKey = "standard"
				}
			case "holo":
				if standardPeers == 0 {
					o.PriceKey = "standard"
				} else if reversePeers == 0 {
					o.PriceKey = "foil"
				}
			}
			if kind == "reverse" && standardPeers > 0 && foilPeers > 0 {
				o.PriceKey = ""
			}
			if detailed && (o.ProductID == nil || unknownPeers > 0) {
				o.PriceKey = ""
			}
			switch o.PriceKey {
			case "standard":
				o.Trend, o.Avg30 = positive(p.Trend), positive(p.Avg30)
			case "foil":
				o.Trend, o.Avg30 = positive(p.FoilTrend), positive(p.FoilAvg30)
			}
			if o.Trend != nil || o.Avg30 != nil {
				o.Updated = p.Updated
				o.Resolution = "mapped"
				if (o.PriceKey == "standard" && standardPeers > 1 && kind == "normal") ||
					(kind == "holo" && foilPeers > 1) ||
					(kind == "reverse" && reversePeers > 1) ||
					(!detailed && (doc.Flags["firstEdition"] || doc.Flags["wPromo"])) {
					o.Resolution = "shared"
				}
			} else {
				o.PriceKey = ""
			}
		}
		result = append(result, o)
	}

	// A sole printing owns the card-level price, even without its own marketplace ID.
	if detailed && len(result) == 1 && result[0].Resolution == "unavailable" &&
		!conflicts[result[0].UpstreamID] {
		applyCardPrice(&result[0], doc.Pricing.Cardmarket)
	}
	return result, nil
}

func applyCardPrice(o *variantObservation, p *marketPrice) {
	if p == nil || (p.Unit != "" && p.Unit != "EUR") ||
		(o.ProductID != nil && !sameProduct(o.ProductID, p.ProductID)) {
		return
	}
	switch o.Type {
	case "normal", "holo":
		o.PriceKey, o.Trend, o.Avg30 = "standard", positive(p.Trend), positive(p.Avg30)
	case "reverse":
		o.PriceKey, o.Trend, o.Avg30 = "foil", positive(p.FoilTrend), positive(p.FoilAvg30)
	default:
		return
	}
	if o.Trend == nil && o.Avg30 == nil {
		o.PriceKey = ""
		return
	}
	o.Updated, o.Resolution = p.Updated, "mapped"
}
