package com.issaczerubbabel.ledgar.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.issaczerubbabel.ledgar.data.local.entity.MerchantRule
import com.issaczerubbabel.ledgar.data.local.entity.MerchantRuleKey

@Dao
interface MerchantRuleDao {

    @Query("SELECT * FROM merchant_rules WHERE merchantNorm = :merchantNorm AND direction = :direction LIMIT 1")
    suspend fun get(merchantNorm: String, direction: String): MerchantRule?

    suspend fun get(key: MerchantRuleKey): MerchantRule? = get(key.merchantNorm, key.direction)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: MerchantRule)
}
