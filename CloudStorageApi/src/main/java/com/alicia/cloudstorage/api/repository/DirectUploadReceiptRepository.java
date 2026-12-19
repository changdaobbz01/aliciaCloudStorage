package com.alicia.cloudstorage.api.repository;

import com.alicia.cloudstorage.api.entity.DirectUploadReceipt;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface DirectUploadReceiptRepository extends JpaRepository<DirectUploadReceipt, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from DirectUploadReceipt r where r.receiptKey = :key")
    Optional<DirectUploadReceipt> lockByKey(@Param("key") String key);
}
