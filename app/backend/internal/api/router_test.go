package api

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"

	"go.uber.org/zap"
)

func TestDocsToggle(t *testing.T) {
	for _, enabled := range []bool{true, false} {
		router := Router(nil, nil, zap.NewNop(), nil, nil, nil, nil, enabled)
		for _, path := range []string{
			"/docs", "/openapi.json", "/openapi.yaml",
			"/openapi-3.0.json", "/openapi-3.0.yaml", "/schemas/CardData.json",
		} {
			rec := httptest.NewRecorder()
			router.ServeHTTP(rec, httptest.NewRequest(http.MethodGet, path, nil))
			if !enabled && rec.Code != http.StatusNotFound {
				t.Errorf("disabled %s returned %d", path, rec.Code)
			}
			if enabled && path != "/schemas/CardData.json" && rec.Code != http.StatusOK {
				t.Errorf("enabled %s returned %d", path, rec.Code)
			}
			if enabled && rec.Code == http.StatusUnauthorized {
				t.Errorf("enabled %s incorrectly requires auth", path)
			}
		}
		for path, status := range map[string]int{
			"/healthz":          http.StatusOK,
			"/v1/catalog/cards": http.StatusUnauthorized,
			"/v1/users/me":      http.StatusUnauthorized,
		} {
			rec := httptest.NewRecorder()
			router.ServeHTTP(rec, httptest.NewRequest(http.MethodGet, path, nil))
			if rec.Code != status {
				t.Errorf("docs=%v %s returned %d, want %d", enabled, path, rec.Code, status)
			}
		}
	}
}

func TestCatalogOpenAPITypes(t *testing.T) {
	router := Router(nil, nil, zap.NewNop(), nil, nil, nil, nil, true)
	rec := httptest.NewRecorder()
	router.ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/openapi.json", nil))
	if rec.Code != http.StatusOK {
		t.Fatalf("OpenAPI endpoint returned %d: %s", rec.Code, rec.Body.String())
	}
	var spec struct {
		Paths      map[string]json.RawMessage `json:"paths"`
		Components struct {
			Schemas map[string]struct {
				Properties map[string]json.RawMessage `json:"properties"`
			} `json:"schemas"`
		} `json:"components"`
	}
	if err := json.Unmarshal(rec.Body.Bytes(), &spec); err != nil {
		t.Fatal(err)
	}
	for _, path := range []string{"/v1/examples", "/v1/examples/{id}"} {
		if _, ok := spec.Paths[path]; ok {
			t.Errorf("obsolete route in OpenAPI: %s", path)
		}
	}
	for name, fields := range map[string][]string{
		"CardData":            {"id", "name", "localId", "category", "set", "attacks", "abilities"},
		"CatalogSet":          {"uuid", "id", "logo", "releaseDate", "serie"},
		"CatalogSeries":       {"id", "name"},
		"Attack":              {"name", "damage", "effect"},
		"Ability":             {"name", "effect"},
		"Variant":             {"id", "type", "subtype", "stamps", "pricing", "isActive"},
		"CardPricing":         {"cardmarket"},
		"CardmarketPrice":     {"trend", "avg30", "resolution", "sourcePriceKey", "source", "updated"},
		"CardmarketReference": {"productId", "standardTrend", "standardAvg30", "foilTrend", "foilAvg30", "updated"},
		"CardResponse":        {"referencePricing", "variants"},
		"PriceSnapshot":       {"variantId", "provider", "currency", "pricing", "fetchedAt", "sourceUpdatedAt"},
		"Filters":             {"types", "rarities", "variants"},
	} {
		schema, ok := spec.Components.Schemas[name]
		if !ok {
			t.Errorf("missing OpenAPI schema %s", name)
			continue
		}
		for _, field := range fields {
			if _, ok := schema.Properties[field]; !ok {
				t.Errorf("missing typed property %s.%s", name, field)
			}
		}
	}
}
