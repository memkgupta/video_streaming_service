package com.vsnt.asset_onboarding.repositories;

import com.vsnt.asset_onboarding.entities.Asset;
import com.vsnt.asset_onboarding.entities.enums.AssetType;
import com.vsnt.asset_onboarding.entities.enums.UploadStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface AssetRepository extends JpaRepository<Asset, Long> {
//    public List<Asset> findAllByUserId(String userId);
    public Asset findById(long id);

    @Query("select a from Asset a where a.assetType = :assetType and a.uploadStatus in :uploadStatuses order by a.id")
    Page<Asset> findByAssetTypeAndUploadStatusIn(
            @Param("assetType") AssetType assetType,
            @Param("uploadStatuses") Collection<UploadStatus> uploadStatuses,
            Pageable pageable
    );
//    public Asset findByVideoId(String mediaId);
}
