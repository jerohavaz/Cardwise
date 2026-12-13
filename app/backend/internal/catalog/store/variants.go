package store

import (
	"crypto/sha256"
	"encoding/hex"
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

type marketplaceIDs struct {
	Cardmarket *int64 `json:"cardmarket"`
}

type upstreamVariant struct {
	ID         string          `json:"variantId"`
	Type       string          `json:"type"`
	Subtype    string          `json:"subtype"`
	Size       string          `json:"size"`
	Foil       string          `json:"foil"`
	Stamps     []string        `json:"stamp"`
	ThirdParty marketplaceIDs  `json:"thirdParty"`
	Pricing    upstreamPricing `json:"pricing"`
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
	Source     string       `json:"source"`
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
	if validProduct(v.ThirdParty.Cardmarket) {
		return v.ThirdParty.Cardmarket
	}
	if v.Pricing.Cardmarket != nil && validProduct(v.Pricing.Cardmarket.ProductID) {
		return v.Pricing.Cardmarket.ProductID
	}
	return nil
}

func sameProduct(a, b *int64) bool {
	return validProduct(a) && validProduct(b) && *a == *b
}

func validProduct(id *int64) bool {
	return id != nil && *id > 0
}

func normalized(s string) string { return strings.ToLower(strings.TrimSpace(s)) }

func placeholder(id string) bool {
	return normalized(id) == "" || normalized(id) == "generated"
}

// Upstream uses the literal ID "generated" for different physical printings.
// Scope a deterministic attribute-based key to the card rather than that ID.
func variantKey(v upstreamVariant) string {
	if !placeholder(v.ID) {
		return "tcgdex:" + strings.TrimSpace(v.ID)
	}
	stamps := make([]string, 0, len(v.Stamps))
	for _, stamp := range v.Stamps {
		stamps = append(stamps, normalized(stamp))
	}
	slices.Sort(stamps)
	stamps = slices.Compact(stamps)
	identity, _ := json.Marshal([]any{
		normalized(v.Type), normalized(v.Subtype), normalized(v.Size),
		normalized(v.Foil), stamps,
	})
	sum := sha256.Sum256(identity)
	return "generated:" + hex.EncodeToString(sum[:])
}

type upstreamCard struct {
	// Flags only veto an ambiguous card-level fallback; they never create printings.
	Flags      map[string]bool   `json:"variants"`
	Details    []upstreamVariant `json:"variants_detailed"`
	Pricing    upstreamPricing   `json:"pricing"`
	ThirdParty marketplaceIDs    `json:"thirdParty"`
}

// Only the unambiguous ordinary printing(s) qualify for card-level fallback.
// Do not fill missing special printings even when their parent has a price.
func ordinary(v upstreamVariant) bool {
	size, subtype := normalized(v.Size), normalized(v.Subtype)
	return (size == "" || size == "standard") &&
		(subtype == "" || subtype == "unlimited" || subtype == "unbegrenzt") &&
		normalized(v.Foil) == "" && len(v.Stamps) == 0
}

func parentProduct(doc upstreamCard) *int64 {
	p := doc.Pricing.Cardmarket
	if p != nil && validProduct(p.ProductID) {
		if validProduct(doc.ThirdParty.Cardmarket) &&
			!sameProduct(p.ProductID, doc.ThirdParty.Cardmarket) {
			return nil
		}
		return p.ProductID
	}
	if validProduct(doc.ThirdParty.Cardmarket) {
		return doc.ThirdParty.Cardmarket
	}
	return nil
}

func marketPriceAvailable(p *marketPrice) bool {
	return p != nil && (p.Unit == "" || p.Unit == "EUR") &&
		(positive(p.Trend) != nil || positive(p.Avg30) != nil ||
			positive(p.FoilTrend) != nil || positive(p.FoilAvg30) != nil)
}

func fallbackAllowed(doc upstreamCard, conflicts map[string]bool) bool {
	pid := parentProduct(doc)
	if !validProduct(pid) || !marketPriceAvailable(doc.Pricing.Cardmarket) ||
		len(conflicts) != 0 || doc.Flags["firstEdition"] || doc.Flags["wPromo"] {
		return false
	}
	normal, holo, reverse := 0, 0, 0
	for _, v := range doc.Details {
		// Limit the change to cards with no usable variant-level pricing at all.
		if !ordinary(v) || marketPriceAvailable(v.Pricing.Cardmarket) {
			return false
		}
		if validProduct(productID(v)) && !sameProduct(productID(v), pid) {
			return false
		}
		if v.Pricing.Cardmarket != nil && validProduct(v.Pricing.Cardmarket.ProductID) &&
			!sameProduct(v.Pricing.Cardmarket.ProductID, pid) {
			return false
		}
		switch normalized(v.Type) {
		case "normal":
			normal++
		case "holo":
			holo++
		case "reverse":
			reverse++
		default:
			return false
		}
	}
	if (doc.Flags["normal"] && normal == 0) || (doc.Flags["holo"] && holo == 0) ||
		(doc.Flags["reverse"] && reverse == 0) {
		return false
	}
	return len(doc.Details) == 1 || (len(doc.Details) == 2 && normal+holo == 1 && reverse == 1)
}

func resolveParent(o *variantObservation, doc upstreamCard) {
	p := doc.Pricing.Cardmarket
	key := "standard"
	trend, avg30 := positive(p.Trend), positive(p.Avg30)
	if o.Type == "reverse" {
		key = "foil"
		trend, avg30 = positive(p.FoilTrend), positive(p.FoilAvg30)
	}
	if trend == nil && avg30 == nil {
		return
	}
	o.ProductID, o.PriceKey, o.Source = parentProduct(doc), key, "card"
	o.Trend, o.Avg30, o.Updated, o.Resolution = trend, avg30, p.Updated, "mapped"
}

// Retain the parent market reference independently and collect every declared
// marketplace ID, even when its price cannot be resolved.
type cardmarketReference struct {
	ProductID     *int64       `json:"productId"`
	StandardTrend *json.Number `json:"standardTrend"`
	StandardAvg30 *json.Number `json:"standardAvg30"`
	FoilTrend     *json.Number `json:"foilTrend"`
	FoilAvg30     *json.Number `json:"foilAvg30"`
	Updated       *string      `json:"updated"`
	Currency      string       `json:"currency"`
}

func marketplaceReference(raw json.RawMessage) ([]int64, []byte, error) {
	var doc upstreamCard
	if err := json.Unmarshal(raw, &doc); err != nil {
		return nil, nil, err
	}
	ids := make([]int64, 0)
	add := func(id *int64) {
		if validProduct(id) {
			ids = append(ids, *id)
		}
	}
	add(doc.ThirdParty.Cardmarket)
	if p := doc.Pricing.Cardmarket; p != nil {
		add(p.ProductID)
	}
	for _, v := range doc.Details {
		add(v.ThirdParty.Cardmarket)
		if p := v.Pricing.Cardmarket; p != nil {
			add(p.ProductID)
		}
	}
	slices.Sort(ids)
	ids = slices.Compact(ids)
	p := doc.Pricing.Cardmarket
	if !marketPriceAvailable(p) {
		return ids, nil, nil
	}
	ref, err := json.Marshal(cardmarketReference{
		ProductID: parentProduct(doc), StandardTrend: positive(p.Trend),
		StandardAvg30: positive(p.Avg30), FoilTrend: positive(p.FoilTrend),
		FoilAvg30: positive(p.FoilAvg30), Updated: p.Updated, Currency: "EUR",
	})
	return ids, ref, err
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
		if v.Type == "" {
			continue
		}

		// Stamp order is not part of the printing identity.
		slices.Sort(v.Stamps)
		v.Stamps = slices.Compact(v.Stamps)

		key := variantKey(v)
		i, exists := index[key]
		if !exists {
			index[key] = len(unique)
			unique = append(unique, v)
			continue
		}

		current := &unique[i]
		if current.Type != v.Type ||
			current.Subtype != v.Subtype ||
			current.Size != v.Size ||
			current.Foil != v.Foil ||
			!slices.Equal(current.Stamps, v.Stamps) {
			conflicts[key] = true
			continue
		}

		// A missing marketplace ID or price can be filled from a duplicate,
		// but contradictory non-null values must not produce a valuation.
		currentProduct, otherProduct := productID(*current), productID(v)
		if currentProduct != nil && otherProduct != nil &&
			!sameProduct(currentProduct, otherProduct) {
			conflicts[key] = true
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
			conflicts[key] = true
		}
	}

	return unique, conflicts
}

func normalizeVariants(raw json.RawMessage) ([]variantObservation, error) {
	var doc upstreamCard
	if err := json.Unmarshal(raw, &doc); err != nil {
		return nil, err
	}
	// Only detailed printing records establish ownership. Flag-only responses
	// are incomplete and must not synthesize printings.
	if len(doc.Details) == 0 {
		return nil, nil
	}

	invalidPrinting := false
	for _, v := range doc.Details {
		if normalized(v.Type) == "" {
			invalidPrinting = true
			break
		}
	}
	var conflicts map[string]bool
	doc.Details, conflicts = deduplicateVariants(doc.Details)

	fallback := !invalidPrinting && fallbackAllowed(doc, conflicts)
	result := make([]variantObservation, 0, len(doc.Details))
	for _, v := range doc.Details {
		kind := strings.ToLower(strings.TrimSpace(v.Type))
		if kind == "" {
			continue
		}
		key := variantKey(v)
		upstreamID := v.ID
		if placeholder(upstreamID) {
			upstreamID = ""
		}
		o := variantObservation{
			Key: key, UpstreamID: upstreamID, Type: kind, Subtype: v.Subtype,
			Size: v.Size, Foil: v.Foil, Stamps: v.Stamps,
			ProductID: productID(v), Resolution: "unavailable",
		}

		if conflicts[key] {
			result = append(result, o)
			continue
		}

		if fallback {
			resolveParent(&o, doc)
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
				if !sameProduct(o.ProductID, productID(other)) {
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
				if standardPeers+foilPeers > 0 {
					o.PriceKey = "foil"
				} else if o.ProductID != nil && positive(p.FoilTrend) == nil && positive(p.FoilAvg30) == nil {
					o.PriceKey = "standard"
				}
			case "holo":
				if standardPeers == 0 {
					o.PriceKey = "standard"
				}
			}
			if kind == "reverse" && standardPeers > 0 && foilPeers > 0 {
				o.PriceKey = ""
			}
			if o.ProductID == nil || unknownPeers > 0 {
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
				o.Source = "variant"
				if (o.PriceKey == "standard" && standardPeers > 1 && kind == "normal") ||
					(kind == "holo" && foilPeers > 1) ||
					(kind == "reverse" && reversePeers > 1) {
					o.Resolution = "shared"
				}
			} else {
				o.PriceKey = ""
			}
		}
		result = append(result, o)
	}
	return result, nil
}
