package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "listings",
    indices = [
        Index(value = ["catalog_id", "brand", "size_label", "last_seen"], name = "ix_listings_rate"),
        Index(value = ["seller_id"], name = "ix_listings_seller"),
    ]
)
data class ListingEntity(
    @PrimaryKey val id: Long,
    val url: String,
    val title: String,
    val brand: String?,
    @ColumnInfo(name = "brand_id") val brandId: Long?,
    @ColumnInfo(name = "catalog_id") val catalogId: Long?,
    @ColumnInfo(name = "size_label") val sizeLabel: String?,
    @ColumnInfo(name = "size_id") val sizeId: Long?,
    val condition: String?,
    val price: Double?,
    @ColumnInfo(name = "service_fee") val serviceFee: Double?,
    @ColumnInfo(name = "total_price") val totalPrice: Double?,
    val currency: String,
    @ColumnInfo(name = "seller_id") val sellerId: Long?,
    @ColumnInfo(name = "seller_login") val sellerLogin: String?,
    @ColumnInfo(name = "photo_url") val photoUrl: String?,
    val favourites: Int,
    @ColumnInfo(name = "created_at_vinted") val createdAtVinted: Long?,
    @ColumnInfo(name = "first_seen") val firstSeen: Double,
    @ColumnInfo(name = "last_seen") val lastSeen: Double,
    @ColumnInfo(name = "gone_at") val goneAt: Double? = null,
    @ColumnInfo(name = "gone_reason") val goneReason: String? = null,
)

@Entity(
    tableName = "price_history",
    indices = [Index(value = ["listing_id", "ts"], name = "ix_ph")]
)
data class PriceHistoryEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    @ColumnInfo(name = "listing_id") val listingId: Long,
    val ts: Double,
    val price: Double,
)

@Entity(tableName = "sellers")
data class SellerEntity(
    @PrimaryKey val id: Long,
    val login: String?,
    val rating: Double?,
    @ColumnInfo(name = "review_count") val reviewCount: Int?,
    @ColumnInfo(name = "last_active") val lastActive: String?,
    val city: String?,
    val country: String?,
    @ColumnInfo(name = "item_count") val itemCount: Int?,
    @ColumnInfo(name = "bundle_discount") val bundleDiscount: String? = null,
    @ColumnInfo(name = "wardrobe_fetched_at") val wardrobeFetchedAt: Double? = null,
)

@Entity(
    tableName = "request_log",
    indices = [Index(value = ["ts"], name = "ix_request_log_ts")]
)
data class RequestLogEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val ts: Double,
    val endpoint: String,
    val status: Int,
    @ColumnInfo(name = "latency_ms") val latencyMs: Int,
    val outcome: String,
)
