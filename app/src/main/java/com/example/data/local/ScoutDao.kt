package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class GoingRateRow(
    val effectivePrice: Double,
    @ColumnInfo(name = "gone_at") val goneAt: Double?,
)

data class RequestOutcomeAggregate(
    val outcome: String,
    val count: Int,
    val avgMs: Double?,
)

@Dao
interface ScoutDao {
    @Query("SELECT * FROM listings WHERE id = :id LIMIT 1")
    suspend fun getListing(id: Long): ListingEntity?

    @Query("SELECT * FROM listings WHERE id IN (:ids)")
    suspend fun getListingsByIds(ids: List<Long>): List<ListingEntity>

    @Query(
        "SELECT * FROM listings WHERE gone_at IS NULL AND price IS NOT NULL AND last_seen >= :since " +
            "ORDER BY COALESCE(total_price, price) ASC"
    )
    suspend fun getRecentAvailableListings(since: Double): List<ListingEntity>

    @Query("SELECT * FROM listings ORDER BY last_seen DESC")
    fun observeAllListings(): Flow<List<ListingEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertListing(entity: ListingEntity)

    @Query(
        "UPDATE listings SET gone_at = COALESCE(gone_at, :now), " +
            "gone_reason = CASE WHEN gone_reason IS NULL OR gone_reason = 'unknown' " +
            "THEN :reason ELSE gone_reason END WHERE id = :id"
    )
    suspend fun markGone(id: Long, now: Double, reason: String)

    @Insert
    suspend fun insertPriceHistory(entry: PriceHistoryEntity)

    @Query("SELECT * FROM price_history WHERE listing_id = :listingId ORDER BY ts ASC")
    suspend fun getPriceHistory(listingId: Long): List<PriceHistoryEntity>

    @Query(
        "SELECT COALESCE(total_price, price) AS effectivePrice, gone_at FROM listings " +
            "WHERE last_seen >= :since AND catalog_id = :catalogId " +
            "AND COALESCE(total_price, price) IS NOT NULL " +
            "AND (:excludeId IS NULL OR id <> :excludeId) " +
            "AND (:brand IS NULL OR brand = :brand) " +
            "AND (:sizeLabel IS NULL OR size_label = :sizeLabel) " +
            "AND (:condition IS NULL OR condition = :condition)"
    )
    suspend fun getGoingRateSamples(
        since: Double,
        catalogId: Long,
        excludeId: Long?,
        brand: String?,
        sizeLabel: String?,
        condition: String?,
    ): List<GoingRateRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSeller(seller: SellerEntity)

    @Query("SELECT * FROM sellers WHERE id = :id LIMIT 1")
    suspend fun getSeller(id: Long): SellerEntity?

    @Insert
    suspend fun insertRequestLog(log: RequestLogEntity)

    @Query("SELECT * FROM request_log WHERE ts >= :since ORDER BY ts ASC")
    suspend fun getRequestLogSince(since: Double): List<RequestLogEntity>

    @Query(
        "SELECT outcome, COUNT(*) AS count, AVG(latency_ms) AS avgMs " +
            "FROM request_log WHERE ts >= :since GROUP BY outcome"
    )
    suspend fun getRequestSummary(since: Double): List<RequestOutcomeAggregate>

    @Query("SELECT COUNT(*) FROM listings")
    suspend fun countListings(): Int

    @Query("SELECT COUNT(*) FROM listings WHERE gone_at IS NULL")
    suspend fun countActiveListings(): Int

    @Query("SELECT COUNT(*) FROM sellers")
    suspend fun countSellers(): Int

    @Query("SELECT COUNT(*) FROM request_log")
    suspend fun countRequests(): Int

    @Query("SELECT COUNT(*) FROM listings")
    fun observeListingsCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM request_log")
    fun observeRequestsCount(): Flow<Int>
}
