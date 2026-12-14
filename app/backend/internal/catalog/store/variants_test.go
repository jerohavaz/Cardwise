package store

import (
	"encoding/json"
	"testing"
)

func TestNormalizeVariants(t *testing.T) {
	tests := []struct {
		name string
		raw  string
		want map[string]string
	}{
		{
			name: "shared product with distinct normal and reverse prices",
			raw: `{"variants_detailed":[
				{"variantId":"n","type":"Normal","thirdParty":{"cardmarket":825929},"pricing":{"cardmarket":{"idProduct":825929,"trend":0.04,"trend-holo":0.20}}},
				{"variantId":"r","type":"Reverse","thirdParty":{"cardmarket":825929},"pricing":{"cardmarket":{"idProduct":825929,"trend":0.04,"trend-holo":0.20}}}
			]}`,
			want: map[string]string{
				"tcgdex:n": "mapped:standard:0.04",
				"tcgdex:r": "mapped:foil:0.20",
			},
		},
		{
			name: "holo-only standard bucket",
			raw: `{"variants_detailed":[
				{"variantId":"h","type":"Holo","thirdParty":{"cardmarket":751687},"pricing":{"cardmarket":{"idProduct":751687,"trend":7.35,"trend-holo":0}}}
			]}`,
			want: map[string]string{"tcgdex:h": "mapped:standard:7.35"},
		},
		{
			name: "stamped and unstamped share product; unpriced variant still imported",
			raw: `{"variants_detailed":[
				{"variantId":"a","type":"Normal","stamp":["1. Auflage"],"thirdParty":{"cardmarket":660185},"pricing":{"cardmarket":{"trend":16.36}}},
				{"variantId":"b","type":"Normal","thirdParty":{"cardmarket":660185},"pricing":{"cardmarket":{"trend":16.36}}},
				{"variantId":"c","type":"Normal"}
			]}`,
			want: map[string]string{
				"tcgdex:a": "shared:standard:16.36",
				"tcgdex:b": "shared:standard:16.36",
				"tcgdex:c": "unavailable::",
			},
		},
		{
			name: "zero and conflicting product IDs are unavailable",
			raw: `{"variants_detailed":[
				{"variantId":"z","type":"Holo","thirdParty":{"cardmarket":1},"pricing":{"cardmarket":{"trend":0}}},
				{"variantId":"bad","type":"Normal","thirdParty":{"cardmarket":2},"pricing":{"cardmarket":{"idProduct":3,"trend":8}}}
			]}`,
			want: map[string]string{"tcgdex:z": "unavailable::", "tcgdex:bad": "unavailable::"},
		},
		{
			name: "duplicate IDs do not inflate peer counts or abort imports",
			raw: `{"variants_detailed":[
				{"variantId":"2fnyg4g536ti0ce2vdsbp0wdf2y","type":"Normal","thirdParty":{"cardmarket":1},"pricing":{"cardmarket":{"trend":2}}},
				{"variantId":"2fnyg4g536ti0ce2vdsbp0wdf2y","type":"Normal","thirdParty":{"cardmarket":1},"pricing":{"cardmarket":{"trend":2}}},
				{"variantId":"r","type":"Reverse","thirdParty":{"cardmarket":1},"pricing":{"cardmarket":{"trend-holo":4}}}
			]}`,
			want: map[string]string{
				"tcgdex:2fnyg4g536ti0ce2vdsbp0wdf2y": "mapped:standard:2",
				"tcgdex:r":                           "mapped:foil:4",
			},
		},
		{
			name: "duplicate with missing price can use compatible observation",
			raw: `{"variants_detailed":[
				{"variantId":"n","type":"Normal","thirdParty":{"cardmarket":1}},
				{"variantId":"n","type":"Normal","thirdParty":{"cardmarket":1},"pricing":{"cardmarket":{"trend":2}}}
			]}`,
			want: map[string]string{"tcgdex:n": "mapped:standard:2"},
		},
		{
			name: "duplicate conflicting price remains trackable but unpriced",
			raw: `{"variants_detailed":[
				{"variantId":"n","type":"Normal","thirdParty":{"cardmarket":1},"pricing":{"cardmarket":{"trend":2}}},
				{"variantId":"n","type":"Normal","thirdParty":{"cardmarket":1},"pricing":{"cardmarket":{"trend":3}}},
				{"variantId":"h","type":"Holo","thirdParty":{"cardmarket":2},"pricing":{"cardmarket":{"trend":5}}}
			]}`,
			want: map[string]string{
				"tcgdex:n": "unavailable::",
				"tcgdex:h": "mapped:standard:5",
			},
		},
		{
			name: "duplicate conflicting metadata does not abort import",
			raw: `{"variants_detailed":[
				{"variantId":"n","type":"Normal","thirdParty":{"cardmarket":1},"pricing":{"cardmarket":{"trend":2}}},
				{"variantId":"n","type":"Holo","thirdParty":{"cardmarket":1},"pricing":{"cardmarket":{"trend":2}}}
			]}`,
			want: map[string]string{"tcgdex:n": "unavailable::"},
		},
		{
			name: "flags alone never create variants even with a parent price",
			raw:  `{"variants":{"normal":true,"reverse":true},"pricing":{"cardmarket":{"idProduct":42,"trend":1.5,"trend-holo":3}}}`,
			want: map[string]string{},
		},
	}
	for _, tc := range tests {
		t.Run(tc.name, func(t *testing.T) {
			got, err := normalizeVariants(json.RawMessage(tc.raw))
			if err != nil || len(got) != len(tc.want) {
				t.Fatalf("variants=%+v err=%v", got, err)
			}
			for _, variant := range got {
				trend := ""
				if variant.Trend != nil {
					trend = variant.Trend.String()
				}
				value := variant.Resolution + ":" + variant.PriceKey + ":" + trend
				if value != tc.want[variant.Key] {
					t.Errorf("%s: got %s want %s", variant.Key, value, tc.want[variant.Key])
				}
			}
		})
	}
}

func TestVariantObservationSQLFieldNames(t *testing.T) {
	id := int64(825929)
	raw, err := json.Marshal(variantObservation{
		Key:        "tcgdex:example",
		UpstreamID: "example",
		ProductID:  &id,
		PriceKey:   "standard",
	})
	if err != nil {
		t.Fatal(err)
	}
	var fields map[string]json.RawMessage
	if err := json.Unmarshal(raw, &fields); err != nil {
		t.Fatal(err)
	}
	for key, want := range map[string]string{
		"upstream_id": `"example"`,
		"product_id":  `825929`,
		"price_key":   `"standard"`,
	} {
		if string(fields[key]) != want {
			t.Errorf("%s: got %s, want %s", key, fields[key], want)
		}
	}
}

func TestConservativeParentFallback(t *testing.T) {
	tests := []struct {
		name, raw string
		want      map[string]string
	}{
		{
			name: "Roselia generated normal and reverse are separate",
			raw: `{"variants":{"normal":true,"reverse":true},"variants_detailed":[
				{"variantId":"generated","type":"normal","size":"Standard"},
				{"variantId":"generated","type":"reverse","size":"Standard"}
			],"pricing":{"cardmarket":{"idProduct":436189,"trend":0.07,"avg30":0.07,"trend-holo":0.24}}}`,
			want: map[string]string{"normal": "card:standard:0.07", "reverse": "card:foil:0.24"},
		},
		{
			name: "Celebi V single holo uses standard bucket",
			raw: `{"variants_detailed":[{"variantId":"generated","type":"holo","size":"Standard"}],
				"pricing":{"cardmarket":{"idProduct":427231,"trend":2.66,"trend-holo":4.67}}}`,
			want: map[string]string{"holo": "card:standard:2.66"},
		},
		{
			name: "special printings cannot inherit parent price",
			raw: `{"variants_detailed":[{"variantId":"n","type":"normal"},{"variantId":"r","type":"reverse","stamp":["Winner"]}],
				"pricing":{"cardmarket":{"idProduct":1,"trend":5,"trend-holo":2}}}`,
			want: map[string]string{"normal": "::", "reverse": "::"},
		},
		{
			name: "missing product identity cannot establish price",
			raw: `{"variants_detailed":[{"variantId":"generated","type":"normal"}],
				"pricing":{"cardmarket":{"trend":5}}}`,
			want: map[string]string{"normal": "::"},
		},
		{
			name: "parent and variant disagree on product",
			raw: `{"variants_detailed":[{"variantId":"n","type":"normal","thirdParty":{"cardmarket":2}}],
				"pricing":{"cardmarket":{"idProduct":1,"trend":5}}}`,
			want: map[string]string{"normal": "::"},
		},
		{
			name: "ambiguous normal plus holo",
			raw: `{"variants_detailed":[{"variantId":"generated","type":"normal"},{"variantId":"generated","type":"holo"}],
				"pricing":{"cardmarket":{"idProduct":1,"trend":5,"trend-holo":2}}}`,
			want: map[string]string{"normal": "::", "holo": "::"},
		},
		{
			name: "one usable bucket does not leak to reverse",
			raw: `{"variants_detailed":[{"variantId":"generated","type":"normal"},{"variantId":"generated","type":"reverse"}],
				"pricing":{"cardmarket":{"idProduct":1,"trend":5,"trend-holo":0}}}`,
			want: map[string]string{"normal": "card:standard:5", "reverse": "::"},
		},
		{
			name: "direct variant pricing wins over card reference",
			raw: `{"variants_detailed":[{"variantId":"n","type":"normal","pricing":{"cardmarket":{"idProduct":1,"trend":7}}}],
				"pricing":{"cardmarket":{"idProduct":1,"trend":5}}}`,
			want: map[string]string{"normal": "variant:standard:7"},
		},
	}
	for _, tc := range tests {
		t.Run(tc.name, func(t *testing.T) {
			got, err := normalizeVariants(json.RawMessage(tc.raw))
			if err != nil || len(got) != len(tc.want) {
				t.Fatalf("variants=%+v err=%v", got, err)
			}
			keys := make(map[string]bool)
			for _, v := range got {
				if keys[v.Key] {
					t.Fatalf("duplicate key %q", v.Key)
				}
				keys[v.Key] = true
				trend := ""
				if v.Trend != nil {
					trend = v.Trend.String()
				}
				value := v.Source + ":" + v.PriceKey + ":" + trend
				if value != tc.want[v.Type] {
					t.Errorf("%s: got %s want %s", v.Type, value, tc.want[v.Type])
				}
			}
			again, err := normalizeVariants(json.RawMessage(tc.raw))
			if err != nil || len(again) != len(got) {
				t.Fatalf("repeat import: %+v %v", again, err)
			}
			for i := range got {
				if got[i].Key != again[i].Key {
					t.Fatal("unstable printing key")
				}
			}
		})
	}
}

func TestMarketplaceReferencePreservesProductClaims(t *testing.T) {
	ids, ref, err := marketplaceReference(json.RawMessage(`{
		"thirdParty":{"cardmarket":1},
		"pricing":{"cardmarket":{"idProduct":1,"trend":3,"trend-holo":4}},
		"variants_detailed":[{"variantId":"n","type":"normal","thirdParty":{"cardmarket":2}}]
	}`))
	if err != nil || len(ids) != 2 || ids[0] != 1 || ids[1] != 2 {
		t.Fatalf("ids=%v err=%v", ids, err)
	}
	var value cardmarketReference
	if err := json.Unmarshal(ref, &value); err != nil || value.StandardTrend == nil ||
		value.StandardTrend.String() != "3" || value.FoilTrend == nil || value.FoilTrend.String() != "4" {
		t.Fatalf("reference=%+v err=%v", value, err)
	}
}
