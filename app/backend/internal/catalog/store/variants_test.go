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
			name: "legacy upstream flags fall back to provisional variants",
			raw:  `{"variants":{"normal":true,"reverse":true},"pricing":{"cardmarket":{"trend":1.5,"trend-holo":3}}}`,
			want: map[string]string{
				"legacy:normal":  "mapped:standard:1.5",
				"legacy:reverse": "mapped:foil:3",
			},
		},
		{
			name: "sole printing without product ID uses card-level price",
			raw: `{"variants_detailed":[{"variantId":"generated","type":"normal"}],
				"pricing":{"cardmarket":{"idProduct":295306,"unit":"EUR","trend":0.08,"trend-holo":0.41}}}`,
			want: map[string]string{"tcgdex:generated": "mapped:standard:0.08"},
		},
		{
			name: "sole reverse printing uses card-level foil price",
			raw: `{"variants_detailed":[{"variantId":"r","type":"Reverse"}],
				"pricing":{"cardmarket":{"trend":0.08,"trend-holo":0.41}}}`,
			want: map[string]string{"tcgdex:r": "mapped:foil:0.41"},
		},
		{
			name: "multiple printings without product IDs stay unpriced",
			raw: `{"variants_detailed":[
				{"variantId":"n","type":"Normal"},
				{"variantId":"r","type":"Reverse"}
			],"pricing":{"cardmarket":{"idProduct":702298,"trend":0.04,"trend-holo":0.12}}}`,
			want: map[string]string{"tcgdex:n": "unavailable::", "tcgdex:r": "unavailable::"},
		},
		{
			name: "sole printing ignores card-level price of another product",
			raw: `{"variants_detailed":[{"variantId":"n","type":"Normal","thirdParty":{"cardmarket":1}}],
				"pricing":{"cardmarket":{"idProduct":2,"trend":5}}}`,
			want: map[string]string{"tcgdex:n": "unavailable::"},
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
