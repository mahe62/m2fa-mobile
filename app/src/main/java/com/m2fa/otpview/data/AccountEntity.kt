package com.m2fa.otpview.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "accounts",
    indices = [Index(value = ["dedup_key"], unique = true)]
)
data class AccountEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "issuer")
    val issuer: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "secret_enc", typeAffinity = ColumnInfo.BLOB)
    val secretEnc: ByteArray,
    @ColumnInfo(name = "dedup_key")
    val dedupKey: String,
    @ColumnInfo(name = "type")
    val type: Int,
    @ColumnInfo(name = "algorithm")
    val algorithm: Int,
    @ColumnInfo(name = "digits")
    val digits: Int,
    @ColumnInfo(name = "period")
    val period: Int,
    @ColumnInfo(name = "counter")
    val counter: Long,
    @ColumnInfo(name = "sort_order")
    val sortOrder: Int,
    @ColumnInfo(name = "created_at")
    val createdAt: Long
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AccountEntity) return false
        return id == other.id &&
            issuer == other.issuer &&
            name == other.name &&
            secretEnc.contentEquals(other.secretEnc) &&
            dedupKey == other.dedupKey &&
            type == other.type &&
            algorithm == other.algorithm &&
            digits == other.digits &&
            period == other.period &&
            counter == other.counter &&
            sortOrder == other.sortOrder &&
            createdAt == other.createdAt
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + issuer.hashCode()
        result = 31 * result + name.hashCode()
        result = 31 * result + secretEnc.contentHashCode()
        result = 31 * result + dedupKey.hashCode()
        result = 31 * result + type
        result = 31 * result + algorithm
        result = 31 * result + digits
        result = 31 * result + period
        result = 31 * result + counter.hashCode()
        result = 31 * result + sortOrder
        result = 31 * result + createdAt.hashCode()
        return result
    }
}

@Entity(tableName = "meta")
data class MetaEntity(
    @PrimaryKey
    @ColumnInfo(name = "key")
    val key: String,
    @ColumnInfo(name = "value", typeAffinity = ColumnInfo.BLOB)
    val value: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MetaEntity) return false
        return key == other.key && value.contentEquals(other.value)
    }

    override fun hashCode(): Int = 31 * key.hashCode() + value.contentHashCode()
}
