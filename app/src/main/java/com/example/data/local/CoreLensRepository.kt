package com.example.data.local

import com.example.core.BlockchainDirectory
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

class CoreLensRepository(
    private val db: CoreLensDatabase,
    val preferences: CoreLensPreferences
) {
    val relays: Flow<List<RelayEndpointEntity>> = db.relayEndpointDao().observeAll()
    val dispatchMessages: Flow<List<DispatchMessageEntity>> = db.dispatchMessageDao().observeAll()
    val attachedSources: Flow<List<AttachedSourceEntity>> = db.attachedSourceDao().observeAll()
    val inspectionHistory: Flow<List<InspectionHistoryEntity>> = db.inspectionHistoryDao().observeRecent()
    val protocolSpecs: Flow<List<ProtocolSpecEntity>> = db.protocolSpecDao().observeAll()

    suspend fun saveRelay(entity: RelayEndpointEntity): Long {
        return if (entity.id == 0L) {
            db.relayEndpointDao().insert(entity)
        } else {
            db.relayEndpointDao().update(entity)
            entity.id
        }
    }

    suspend fun deleteRelay(id: Long) = db.relayEndpointDao().deleteById(id)

    suspend fun saveDispatchMessage(entity: DispatchMessageEntity): Long =
        db.dispatchMessageDao().insert(entity)

    suspend fun updateDispatchMessage(entity: DispatchMessageEntity) =
        db.dispatchMessageDao().update(entity)

    suspend fun deleteDispatchMessage(id: Long) =
        db.dispatchMessageDao().deleteById(id)

    suspend fun saveAttachedSource(entity: AttachedSourceEntity): Long =
        db.attachedSourceDao().insert(entity)

    suspend fun deleteAttachedSource(id: Long) =
        db.attachedSourceDao().deleteById(id)

    suspend fun recordInspection(toolType: String, inputValue: String, summaryLabel: String) {
        if (inputValue.isBlank()) return
        db.inspectionHistoryDao().insert(
            InspectionHistoryEntity(
                toolType = toolType,
                inputValue = inputValue,
                summaryLabel = summaryLabel
            )
        )
    }

    suspend fun clearInspectionHistory() = db.inspectionHistoryDao().clearAll()

    suspend fun ensureDefaultSpecsSeeded() {
        if (db.protocolSpecDao().count() == 0) {
            seedDefaultSpecs()
        }
    }

    suspend fun resetDefaultSpecs() {
        db.protocolSpecDao().clearAll()
        seedDefaultSpecs()
    }

    private suspend fun seedDefaultSpecs() {
        val now = System.currentTimeMillis()
        val netEntities = BlockchainDirectory.networksAZ.map { spec ->
            ProtocolSpecEntity(
                specKind = "NETWORK",
                name = spec.name,
                tickerOrEcosystem = spec.ticker,
                familyOrEncoding = spec.family,
                chainIdOrInterface = spec.chainIdentifier,
                addressEncoding = spec.addressEncoding,
                rpcDialect = spec.defaultRpcDialect,
                probeMethod = spec.probeMethod,
                probeParamsJson = spec.probeParamsJson,
                blockTimeTarget = spec.blockTimeTarget,
                notes = spec.routingNotes,
                updatedAt = now
            )
        }
        val tokenEntities = BlockchainDirectory.tokenStandardsAZ.map { tok ->
            ProtocolSpecEntity(
                specKind = "TOKEN",
                name = tok.standard,
                tickerOrEcosystem = tok.ecosystem,
                familyOrEncoding = tok.encodingModel,
                chainIdOrInterface = tok.interfaceSpec,
                notes = tok.notes,
                updatedAt = now
            )
        }
        db.protocolSpecDao().insertAll(netEntities + tokenEntities)
    }

    suspend fun saveProtocolSpec(entity: ProtocolSpecEntity): Long {
        return if (entity.id == 0L) {
            db.protocolSpecDao().insert(entity)
        } else {
            db.protocolSpecDao().update(entity)
            entity.id
        }
    }

    suspend fun deleteProtocolSpec(id: Long) = db.protocolSpecDao().deleteById(id)

    fun serializeSpecsToJson(specs: List<ProtocolSpecEntity>): String {
        val arr = JSONArray()
        specs.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("kind", s.specKind)
                    put("name", s.name)
                    put("tickerOrEcosystem", s.tickerOrEcosystem)
                    put("familyOrEncoding", s.familyOrEncoding)
                    put("chainIdOrInterface", s.chainIdOrInterface)
                    put("addressEncoding", s.addressEncoding)
                    put("rpcDialect", s.rpcDialect)
                    put("probeMethod", s.probeMethod)
                    put("probeParamsJson", s.probeParamsJson)
                    put("blockTimeTarget", s.blockTimeTarget)
                    put("notes", s.notes)
                }
            )
        }
        return JSONObject().apply {
            put("app", "CoreLens")
            put("exportedAtMillis", System.currentTimeMillis())
            put("count", specs.size)
            put("specs", arr)
        }.toString(2)
    }
}
