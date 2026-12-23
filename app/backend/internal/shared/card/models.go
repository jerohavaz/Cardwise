package card

import (
	"encoding/json"
	"fmt"
	"time"

	"github.com/google/uuid"
)

// Card contains the stored metadata and internal object keys, not public URLs.
type Card struct {
	ID               uuid.UUID            `json:"id"`
	IsActive         bool                 `json:"isActive"`
	Locale           string               `json:"locale"`
	Data             CardData             `json:"data"`
	Variants         []Variant            `json:"variants"`
	ReferencePricing *CardmarketReference `json:"referencePricing" doc:"Card-level market reference, not a variant valuation"`
	ImageLow         *string              `json:"imageLow"`
	ImageHigh        *string              `json:"imageHigh"`
}

type CardData struct {
	ID          string     `json:"id" doc:"TCGdex card ID"`
	LocalID     string     `json:"localId" doc:"Collector number, including leading zeros or suffixes"`
	Name        string     `json:"name"`
	Image       *string    `json:"image,omitempty" doc:"Upstream asset base URL; use imageLow or imageHigh to render"`
	Category    string     `json:"category"`
	Rarity      *string    `json:"rarity,omitempty"`
	Set         CatalogSet `json:"set"`
	Types       []string   `json:"types,omitempty"`
	HP          *int32     `json:"hp,omitempty" minimum:"0"`
	Description *string    `json:"description,omitempty"`
	Attacks     []Attack   `json:"attacks,omitempty"`
	Abilities   []Ability  `json:"abilities,omitempty"`
	Effect      *string    `json:"effect,omitempty"`
	Updated     *time.Time `json:"updated,omitempty"`
}

type CatalogSeries struct {
	ID   string `json:"id" doc:"TCGdex series ID"`
	Name string `json:"name"`
}

// CatalogSet carries an object key internally and a backend logo URL at the HTTP boundary.
type CatalogSet struct {
	ID          string        `json:"id" doc:"TCGdex set ID"`
	UUID        string        `json:"uuid" format:"uuid" doc:"Internal set UUID"`
	Name        string        `json:"name"`
	ReleaseDate *string       `json:"releaseDate,omitempty" format:"date"`
	Logo        *string       `json:"logo" doc:"Backend logo URL, if available"`
	Serie       CatalogSeries `json:"serie"`
}

type Attack struct {
	Name   *string `json:"name,omitempty"`
	Damage *Damage `json:"damage,omitempty" doc:"Damage display value, e.g. 10, 20+, 30×"`
	Effect *string `json:"effect,omitempty"`
}

type Ability struct {
	Name   *string `json:"name,omitempty"`
	Effect *string `json:"effect,omitempty"`
}

// Damage normalizes both numeric and textual upstream damage to display text.
// Existing JSONB records containing either representation remain readable.
type Damage string

func (d *Damage) UnmarshalJSON(raw []byte) error {
	var text string
	if err := json.Unmarshal(raw, &text); err == nil {
		*d = Damage(text)
		return nil
	}
	var number json.Number
	if err := json.Unmarshal(raw, &number); err != nil {
		return fmt.Errorf("invalid attack damage: %w", err)
	}
	*d = Damage(number.String())
	return nil
}

type CardPricing struct {
	// Makes the schema nullable: a variant's pricing is null if no reliable price exists.
	_          struct{}         `json:"-" nullable:"true"`
	Cardmarket *CardmarketPrice `json:"cardmarket,omitempty"`
}

type CardmarketReference struct {
	// Makes the schema nullable: referencePricing is null if missing or conflicting.
	_             struct{}   `json:"-" nullable:"true"`
	ProductID     int64      `json:"productId" doc:"Cardmarket product associated with the card-level reference"`
	StandardTrend *float64   `json:"standardTrend" minimum:"0"`
	StandardAvg30 *float64   `json:"standardAvg30" minimum:"0"`
	FoilTrend     *float64   `json:"foilTrend" minimum:"0"`
	FoilAvg30     *float64   `json:"foilAvg30" minimum:"0"`
	Updated       *time.Time `json:"updated"`
	Currency      string     `json:"currency" enum:"EUR"`
}

type CardmarketPrice struct {
	Trend          *float64   `json:"trend" minimum:"0" doc:"Trend price in EUR; null if unavailable"`
	Avg30          *float64   `json:"avg30" minimum:"0" doc:"30-day average in EUR; null if unavailable"`
	Resolution     string     `json:"resolution" enum:"mapped,shared,unavailable" doc:"Reliability of the price-to-variant mapping. mapped: price attributable to the variant; shared: price shared across multiple variants; unavailable: no reliable price."`
	SourcePriceKey *string    `json:"sourcePriceKey" enum:"standard,foil"`
	Source         *string    `json:"source" enum:"variant,card" doc:"Upstream variant price or conservative card-level fallback; null if unavailable"`
	Currency       string     `json:"currency"`
	FetchedAt      time.Time  `json:"fetchedAt"`
	Updated        *time.Time `json:"updated" doc:"Upstream price update timestamp"`
}

type Variant struct {
	ID       uuid.UUID    `json:"id"`
	TCGdexID *string      `json:"tcgdexId"`
	Type     string       `json:"type"`
	Subtype  *string      `json:"subtype"`
	Size     *string      `json:"size"`
	Foil     *string      `json:"foil"`
	Stamps   []string     `json:"stamps"`
	IsActive bool         `json:"isActive"`
	Pricing  *CardPricing `json:"pricing"`
}

type Filters struct {
	Types    []string `json:"types"`
	Rarities []string `json:"rarities"`
	Variants []string `json:"variants"`
}
