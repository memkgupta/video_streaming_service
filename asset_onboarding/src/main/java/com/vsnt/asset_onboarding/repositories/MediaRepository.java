package com.vsnt.asset_onboarding.repositories;

import com.vsnt.asset_onboarding.entities.Media;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface MediaRepository extends JpaRepository<Media, UUID> , JpaSpecificationExecutor<Media> {
    Optional<Media> findByVideoAsset_Id(Long assetId);

    /**
     * Updates only caption columns. This avoids racing with the transcoding
     * finish handler, which saves the whole Media entity when it marks the
     * media READY.
     */
    @Modifying
    @Query("""
            update Media m
               set m.captionsUrl = :captionsUrl,
                   m.captionsSrtUrl = :captionsSrtUrl,
                   m.captionsLanguage = :language
             where m.id = :mediaId
            """)
    int updateCaptions(
            @Param("mediaId") UUID mediaId,
            @Param("captionsUrl") String captionsUrl,
            @Param("captionsSrtUrl") String captionsSrtUrl,
            @Param("language") String language
    );
}
