package card

import "github.com/google/uuid"

type PricelessVariant struct {
	ID       uuid.UUID `json:"id"`
	TCGdexID *string   `json:"tcgdexId"`
	Type     string    `json:"type"`
	Subtype  *string   `json:"subtype"`
	Size     *string   `json:"size"`
	Foil     *string   `json:"foil"`
	Stamps   []string  `json:"stamps"`
	IsActive bool      `json:"isActive"`
}

type PricelessCard struct {
	ID        string             `json:"id" format:"uuid"`
	IsActive  bool               `json:"isActive"`
	Locale    string             `json:"locale"`
	Data      CardData           `json:"data"`
	Variants  []PricelessVariant `json:"variants"`
	ImageLow  *string            `json:"imageLow"`
	ImageHigh *string            `json:"imageHigh"`
}

func PricelessVariantOutput(v Variant) PricelessVariant {
	return PricelessVariant{
		ID:       v.ID,
		TCGdexID: v.TCGdexID,
		Type:     v.Type,
		Subtype:  v.Subtype,
		Size:     v.Size,
		Foil:     v.Foil,
		Stamps:   v.Stamps,
		IsActive: v.IsActive,
	}
}

func PricelessCardOutput(c Card) PricelessCard {
	full := CardOutput(c)
	variants := make([]PricelessVariant, 0, len(full.Variants))
	for _, v := range full.Variants {
		variants = append(variants, PricelessVariantOutput(v))
	}
	return PricelessCard{
		ID:        full.ID,
		IsActive:  full.IsActive,
		Locale:    full.Locale,
		Data:      full.Data,
		Variants:  variants,
		ImageLow:  full.ImageLow,
		ImageHigh: full.ImageHigh,
	}
}
