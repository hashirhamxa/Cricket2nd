package livecricket.livecrickettv.cricketstreaming.network

import android.util.Log
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import livecricket.livecrickettv.cricketstreaming.BuildConfig
import livecricket.livecrickettv.cricketstreaming.database.*
import livecricket.livecrickettv.cricketstreaming.linksSync.LiveSyncManager
import livecricket.livecrickettv.cricketstreaming.secuirty.DatabaseCryptoManager
import livecricket.livecrickettv.cricketstreaming.secuirty.SecurePayloadEngine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.collections.get
import kotlin.collections.sort
import kotlin.text.category

@Singleton
class AppRepository @Inject constructor(
    private val apiService: ApiService,
    private val appDao: AppDao
) {
    @Volatile
    private var lastConfigFetchTime: Long = 0L

    companion object {
        private const val CURRENT_PACKAGE = "livecrickettv.livecrickettvhd.livecrickettvhdstreaming"
        private const val FILTER_HIGHLIGHTS_BY_VISIBILITY = true
    }

    private fun isItemVisible(isVisible: Boolean?): Boolean = isVisible == true

    private fun isExcludedForThisApp(excluded: String?): Boolean {
        if (excluded.isNullOrBlank()) return false
        return excluded.contains(CURRENT_PACKAGE, ignoreCase = true)
    }

    private fun shouldInclude(isVisible: Boolean?, excluded: String?): Boolean =
        isItemVisible(isVisible) && !isExcludedForThisApp(excluded)

    suspend fun fetchAndSaveConfig(
        force: Boolean = false,
        onResult: (Boolean, String?) -> Unit = { _, _ -> }
    ): Boolean = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!force && (now - lastConfigFetchTime) < 20_000L) {
            Log.d("AppRepository", "fetchAndSaveConfig: Throttled (fetched ${now - lastConfigFetchTime}ms ago)")
            withContext(Dispatchers.Main) {
                onResult(true, null)
            }
            return@withContext true
        }
        Log.d("AppRepository", "fetchAndSaveConfig: Starting API call")
        try {
            val response = apiService.getAppConfig("Bearer ${BuildConfig.API_TOKEN}")
            Log.d("AppRepository", "fetchAndSaveConfig: Response received")

            val saved = saveConfig(response, filterLocally = true, source = "main")
            if (saved) {
                lastConfigFetchTime = System.currentTimeMillis()
                Log.d("AppRepository", "fetchAndSaveConfig: Success - Data saved to DB")
                withContext(Dispatchers.Main) {
                    onResult(true, null)
                }
                true
            } else {
                Log.e("AppRepository", "fetchAndSaveConfig: Error - Data list is empty")
                withContext(Dispatchers.Main) {
                    onResult(false, "No data available from server")
                }
                false
            }
        } catch (e: Exception) {
            Log.e("AppRepository", "fetchAndSaveConfig: Exception occurred " + e.message, e)
            e.printStackTrace()
            withContext(Dispatchers.Main) {
                onResult(false, e.message ?: "Server connection error")
            }
            false
        }
    }

    private suspend fun saveConfig(
        response: ApiResponse,
        filterLocally: Boolean = true,
        source: String = "main"
    ): Boolean {
        if (response.data.isEmpty()) {
            Log.e("AppRepository", "saveConfig: Error - Data list is empty (source=$source)")
            return false
        }
        Log.d("AppRepository", "saveConfig: Data received, processing (filterLocally=$filterLocally, source=$source)...")
        val appData = response.data[0]
        val appEntity = AppEntity(
            id = appData.id,
            packageName = appData.packageName,
            appName = appData.appName,
            appType = appData.appType,
            category = appData.category,
            currentVersion = appData.currentVersion,
            updateRequired = appData.updateRequired,
            isActive = appData.isActive,
            newPackageName = appData.newPackageName,
            licenseKey = appData.licenseKey,
            productId = appData.productId,
            socialMediaLinks = appData.socialMediaLinks?.let { Gson().toJson(it) },
            adsTimeCountDown = appData.adsTimeCountDown,
            interstitialPlatform = appData.interstitialPlatform,
            bannerPlatform = appData.bannerPlatform,
            rewardedInterstitialBetaPlatform = appData.rewardedInterstitialBetaPlatform,
            rewardedPlatform = appData.rewardedPlatform,
            nativeAdvancedPlatform = appData.nativeAdvancedPlatform,
            appOpenPlatform = appData.appOpenPlatform,
            appIdPlatform = appData.appIdPlatform
        )

        val adEntities = appData.ads?.map { ad ->
            AdEntity(
                id = ad.id,
                platform = ad.platform,
                adUnitId = ad.adUnitId,
                adPlacement = ad.adPlacement,
                priority = ad.priority,
                isActive = ad.isActive,
                frequencyCap = ad.frequencyCap,
                appId = appData.id
            )
        } ?: emptyList()

        val streamingEntities = mutableListOf<StreamingEntity>()
        val scoreEntities = mutableListOf<ScoreEntity>()
        val tournamentEntities = mutableListOf<TournamentEntity>()
        val eventEntities = mutableListOf<EventEntity>()
        val highlightEntities = mutableListOf<HighlightEntity>()
        val linkEntities = mutableListOf<LinkEntity>()

        appData.streaming?.forEach { streamingWrapper ->
            streamingWrapper.streamingId?.let { streaming ->
                streamingEntities.add(
                    StreamingEntity(
                        id = streaming.id,
                        status = streaming.status,
                        showCricketHighlights = streaming.showCricketHighlights,
                        showFootballHighlights = streaming.showFootballHighlights,
                        showOtherSportsHighlights = streaming.showOtherSportsHighlights,
                        newAppOutsideUrl = streaming.newAppOutsideUrl,
                        forceNewAppOutsideUrl = streaming.forceNewAppOutsideUrl,
                        appSportType = streaming.appSportType,
                        bannerAds = streaming.bannerAds,
                        onPauseAd = streaming.onPauseAd,
                        showOtherSports = streaming.showOtherSports,
                        liveCricket = streaming.liveCricket,
                        liveFootball = streaming.liveFootball,
                        liveOtherSport = streaming.liveOtherSport,
                        splashImageLink = streaming.splashImageLink,
                        otherSports = streaming.otherSports,
                        showScore = streaming.showScore,
                        outsideUrlTitle = streaming.outsideUrlTitle,
                        outsideUrlDescription = streaming.outsideUrlDescription,
                        outsideUrlImageUrl = streaming.outsideUrlImageUrl,
                        name = streaming.name,
                        showAppPromotionInList = streaming.showAppPromotionInList,
                        appId = appData.id
                    )
                )

                streaming.scores?.forEach { score ->
                    scoreEntities.add(
                        ScoreEntity(
                            type = score.type,
                            api = score.api,
                            status = score.status,
                            streamingId = streaming.id
                        )
                    )
                }

                streaming.tournaments?.forEach { tournamentWrapper ->
                    tournamentWrapper.tournamentsId?.let { tournament ->
                        tournamentEntities.add(
                            TournamentEntity(
                                id = tournamentWrapper.id,
                                status = tournament.status,
                                name = tournament.name,
                                thumbUrl = tournament.thumbUrl,
                                isVisible = tournament.isVisible,
                                startTime = tournament.startTime,
                                endTime = tournament.endTime,
                                description = tournament.description,
                                sportType = tournament.sportType,
                                excludedAppPackageNames = tournament.excludedAppPackageNames,
                                streamingId = streaming.id,
                                sort = tournament.sort                                    )
                        )

                        tournament.events?.forEach { eventWrapper ->
                            eventWrapper.eventsId?.let { event ->
                                eventEntities.add(
                                    EventEntity(
                                        id = eventWrapper.id,
                                        realEventId = event.id,
                                        eventName = event.eventName,
                                        eventSlug = event.eventSlug,
                                        eventThumbUrl = event.eventThumbUrl,
                                        eventUrl = event.eventUrl,
                                        isHighlight = event.isHighlight,
                                        isVisible = event.isVisible,
                                        startTime = event.startTime,
                                        endTime = event.endTime,
                                        description = event.description,
                                        teamAName = event.teamAName,
                                        teamAImage = event.teamAImage,
                                        teamBName = event.teamBName,
                                        teamBUrl = event.teamBUrl,
                                        metadata = event.metadata,
                                        isLive = event.isLive,
                                        excludedAppPackageNames = event.excludedAppPackageNames,
                                        tournamentId = tournamentWrapper.id,
                                        sort = event.sort
                                    )
                                )

                                event.highlights?.forEach { highlightWrapper ->
                                    highlightWrapper.highlightsId?.let { highlight ->
                                        highlightEntities.add(
                                            HighlightEntity(
                                                id = highlightWrapper.id,
                                                linkName = highlight.linkName,
                                                linkUrl = SecurePayloadEngine.decodePayload(
                                                    highlight.linkUrl
                                                ),                                                        linkImage = highlight.linkImage,
                                                durationSeconds = highlight.durationSeconds,
                                                viewCount = highlight.viewCount,
                                                isVisible = highlight.isVisible,
                                                publishedAt = highlight.publishedAt,
                                                eventId = event.id
                                            )
                                        )
                                    }
                                }

                                event.links?.forEach { linkWrapper ->
                                    linkWrapper.linksId?.let { link ->
                                        val decryptedUrl =
                                            SecurePayloadEngine.decodePayload(link.linkUrl)
                                        val decryptedMpd =
                                            SecurePayloadEngine.decodePayload(link.mpdLink)
                                        val decryptedKey =
                                            SecurePayloadEngine.decodePayload(link.mpdKey)
                                        val decryptedReferer =
                                            SecurePayloadEngine.decodePayload(link.refererHeader)
                                        val decryptedOrigin =
                                            SecurePayloadEngine.decodePayload(link.originHeader)
                                        val decryptedUserAgent =
                                            SecurePayloadEngine.decodePayload(link.userAgentHeader)
                                        linkEntities.add(
                                            LinkEntity(
                                                id = linkWrapper.id,
                                                linkName = link.linkName,
                                                linkUrl = DatabaseCryptoManager.encrypt(
                                                    decryptedUrl
                                                ),
                                                linkType = link.linkType,
                                                mpdLink = DatabaseCryptoManager.encrypt(
                                                    decryptedMpd
                                                ),
                                                mpdKey = DatabaseCryptoManager.encrypt(
                                                    decryptedKey
                                                ),
                                                linkImage = link.linkImage,
                                                isVisible = link.isVisible,
                                                priority = link.priority,
                                                excludedAppPackageNames = link.excludedAppPackageNames,
                                                refererHeader = DatabaseCryptoManager.encrypt(decryptedReferer),
                                                originHeader = DatabaseCryptoManager.encrypt(decryptedOrigin),
                                                userAgentHeader = DatabaseCryptoManager.encrypt(decryptedUserAgent),
                                                showCopyrightBlocker = link.showCopyrightBlocker,
                                                copyrightBlockerPosition = link.copyrightBlockerPosition,
                                                copyrightBlockerSize = link.copyrightBlockerSize,
                                                showTimer = link.showTimer,
                                                showTimerUntill = link.showTimerUntill,
                                                eventId = event.id
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        appDao.clearAndInsert(
            appEntity,
            adEntities,
            streamingEntities,
            tournamentEntities,
            eventEntities,
            highlightEntities,
            linkEntities,
            scoreEntities
        )
        Log.d("AppRepository", "saveConfig: Success - Data saved to DB (source=$source)")
        return true
    }

    suspend fun fetchAndSaveConfigFromBackup(): Boolean = withContext(Dispatchers.IO) {
        Log.d("AppRepository", "fetchAndSaveConfigFromBackup: Starting backup API call")
        try {
            val auth = okhttp3.Credentials.basic(BuildConfig.BACKUP_USER, BuildConfig.BACKUP_PASS)
            val response = apiService.getBackupConfig(auth)
            Log.d("AppRepository", "fetchAndSaveConfigFromBackup: Response received")

            val saved = saveConfig(response, filterLocally = true, source = "backup")
            if (saved) {
                Log.d("AppRepository", "fetchAndSaveConfigFromBackup: Success - Backup data saved to DB")
                true
            } else {
                Log.e("AppRepository", "fetchAndSaveConfigFromBackup: Error - Backup data list is empty")
                false
            }
        } catch (e: Exception) {
            Log.e("AppRepository", "fetchAndSaveConfigFromBackup: Exception occurred " + e.message, e)
            e.printStackTrace()
            false
        }
    }
    private fun decryptLinkEntity(entity: LinkEntity): LinkEntity {
        return entity.copy(
            linkUrl = DatabaseCryptoManager.decrypt(entity.linkUrl),
            mpdLink = DatabaseCryptoManager.decrypt(entity.mpdLink),
            mpdKey = DatabaseCryptoManager.decrypt(entity.mpdKey),
            refererHeader = DatabaseCryptoManager.decrypt(entity.refererHeader),
            originHeader = DatabaseCryptoManager.decrypt(entity.originHeader),
            userAgentHeader = DatabaseCryptoManager.decrypt(entity.userAgentHeader)
        )
    }
    suspend fun getAllAds(): List<AdEntity> {
        return appDao.getAllAds()
    }

    suspend fun getApp(): AppEntity? {
        return appDao.getApp()
    }

    fun getAppFlow(): Flow<AppEntity?> {
        return appDao.getAppFlow()
    }

    suspend fun getStreamingData(appId: Int): List<StreamingWithTournaments> {
        return appDao.getStreamingWithTournaments(appId)
    }

    fun getStreamingDataFlow(appId: Int): Flow<List<StreamingWithTournaments>> {
        return appDao.getStreamingWithTournamentsFlow(appId)
    }

    suspend fun getEventsForTournament(tournamentId: Int): List<EventEntity> {
        return appDao.getEventsForTournament(tournamentId)
    }

    fun getEventsForTournamentFlow(tournamentId: Int): Flow<List<EventEntity>> {
        return appDao.getEventsForTournamentFlow(tournamentId)
    }

    suspend fun getHighlightEventsForTournament(tournamentId: Int): List<EventEntity> {
        return appDao.getHighlightEventsForTournament(tournamentId)
    }

    fun getHighlightEventsForTournamentFlow(tournamentId: Int): Flow<List<EventEntity>> {
        return appDao.getHighlightEventsForTournamentFlow(tournamentId)
    }

    suspend fun getTournamentsWithEventsBySportType(sportType: String): List<TournamentWithEvents> {
        return appDao.getTournamentsWithEventsBySportType(sportType)
    }

    fun getTournamentsWithEventsBySportTypeFlow(sportType: String): Flow<List<TournamentWithEvents>> {
        return appDao.getTournamentsWithEventsBySportTypeFlow(sportType)
    }

    suspend fun getTrendingTournamentsWithEvents(): List<TournamentWithEvents> {
        return appDao.getTrendingTournamentsWithEvents()
    }

    fun getTrendingTournamentsWithEventsFlow(): Flow<List<TournamentWithEvents>> {
        return appDao.getTrendingTournamentsWithEventsFlow()
    }

    suspend fun getLinksForEvent(eventId: Int): List<LinkEntity> {
        return appDao.getLinksForEvent(eventId).map { decryptLinkEntity(it) }
    }

    fun getLinksForEventFlow(eventId: Int): Flow<List<LinkEntity>> {
        return appDao.getLinksForEventFlow(eventId).map { list ->
            list.map { decryptLinkEntity(it) }
        }
    }

    suspend fun getHighlightsForEvent(eventId: Int): List<HighlightEntity> {
        return appDao.getHighlightsForEvent(eventId)
    }

    fun getHighlightsForEventFlow(eventId: Int): Flow<List<HighlightEntity>> {
        return appDao.getHighlightsForEventFlow(eventId)
    }

    suspend fun getPendingSyncForEvent(eventId: Int): PendingEventSyncEntity? {
        return appDao.getPendingSyncForEvent(eventId)
    }

    suspend fun getLastSyncTimestamp(eventId: Int): Long? {
        return appDao.getLastSyncTimestamp(eventId)
    }

    suspend fun insertOrUpdatePendingSync(pendingSync: PendingEventSyncEntity) {
        appDao.insertOrUpdatePendingSync(pendingSync)
    }
}
