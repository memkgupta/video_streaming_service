package com.vsnt.asset_onboarding.repositories;

import com.vsnt.asset_onboarding.entities.AssetAESKey;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AssetAESKeyRepository extends JpaRepository<AssetAESKey, UUID> {
    Optional<AssetAESKey> findByAssetID(String assetId);

    @Query("select k.assetID from AssetAESKey k where k.assetID is not null")
    List<String> findAllAssetIDs();
}
