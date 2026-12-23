package service

import "go.uber.org/zap"

type Service struct {
	repo   Repository
	source Source
	assets AssetStorage
	log    *zap.Logger
}

func New(repo Repository, source Source, assets AssetStorage, logger *zap.Logger) *Service {
	return &Service{
		repo:   repo,
		source: source,
		assets: assets,
		log:    logger.Named("catalog.service"),
	}
}
