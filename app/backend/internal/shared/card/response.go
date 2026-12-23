package card

type CardResponse struct {
	ID               string               `json:"id" format:"uuid"`
	IsActive         bool                 `json:"isActive"`
	Locale           string               `json:"locale"`
	Data             CardData             `json:"data"`
	Variants         []Variant            `json:"variants"`
	ReferencePricing *CardmarketReference `json:"referencePricing" doc:"Card-level market reference, not a variant valuation; null if missing or conflicting"`
	ImageLow         *string              `json:"imageLow"`
	ImageHigh        *string              `json:"imageHigh"`
}

func CardOutput(c Card) CardResponse {
	result := CardResponse{
		ID:               c.ID.String(),
		Locale:           c.Locale,
		IsActive:         c.IsActive,
		Data:             c.Data,
		Variants:         c.Variants,
		ReferencePricing: c.ReferencePricing,
	}
	result.Data.Set = setOutput(result.Data.Set)
	if c.ImageLow != nil {
		v := "/v1/catalog/cards/" + result.ID + "/image/low"
		result.ImageLow = &v
	}
	if c.ImageHigh != nil {
		v := "/v1/catalog/cards/" + result.ID + "/image/high"
		result.ImageHigh = &v
	}
	return result
}

func setOutput(set CatalogSet) CatalogSet {
	if set.Logo != nil && *set.Logo != "" && set.UUID != "" {
		url := "/v1/catalog/sets/" + set.UUID + "/logo"
		set.Logo = &url
	} else {
		set.Logo = nil
	}
	return set
}
