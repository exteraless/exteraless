package app.exteraless.general

import android.content.SharedPreferences
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import tw.nekomimi.nekogram.NekoConfig
import tw.nekomimi.nekogram.config.ConfigItem
import xyz.nextalone.nagram.NaConfig

/**
 * Настройки экранов «General» и «Other» раздела openExtera.
 *
 * Схема повторяет [app.exteraless.OpenExteraConfig]: те же SharedPreferences, тот же [ConfigItem].
 * Здесь живут ТОЛЬКО те настройки, которых нет ни в NekoConfig, ни в NaConfig, ни в
 * OpenExteraConfig — всё остальное экраны берут из существующих ConfigItem, чтобы не плодить дубли.
 * Ключи с префиксом OEGeneral.
 */
object GeneralConfig {

    private val sync = Any()
    private val configs = ArrayList<ConfigItem>()

    @JvmStatic
    fun getConfigTypes(): Map<String, Int> = configs.associate { it.key to it.type }

    @Volatile
    private var configLoaded = false

    @JvmStatic
    fun getPreferences(): SharedPreferences = NekoConfig.getPreferences()

    @JvmField
    val botPrivacyEnabled = addConfig("OEGeneralBotPrivacyEnabled", ConfigItem.configTypeBool, false)

    @JvmField
    val botPrivacyAlwaysAsk = addConfig("OEGeneralBotPrivacyAlwaysAsk", ConfigItem.configTypeBool, false)

    // Telegram user ID, never an account slot (slots are reused after logout).
    @JvmField
    val botPrivacyUserId = addConfig("OEGeneralBotPrivacyUserId", ConfigItem.configTypeLong, 0L)

    /**
     * «Download Speed Boost» — трёхпозиционный выбор (0: обычный, 1: быстрый,
     * 2: максимальный). Применяется в FileLoadOperation.updateParams: уровень 2
     * берёт куски по мегабайту и двенадцать параллельных запросов, уровень 1 —
     * по полмегабайта и восемь.
     */
    @JvmField
    val downloadSpeedBoost = addConfig("OEGeneralDownloadSpeedBoost", ConfigItem.configTypeInt, 0)

    @JvmStatic
    fun downloadSpeedBoost(): Int = downloadSpeedBoost.Int()

    /**
     * Показывать ли вход в настройки NagramX («N-Settings») в общем списке настроек.
     *
     * По умолчанию выключено: форк ведёт свои экраны, а параллельный набор от
     * апстрима сбивает — те же настройки лежат в двух местах и расходятся.
     * Кому нужны редкие вещи, которых у нас нет (переводчик, экспериментальное),
     * включают строку здесь.
     */
    @JvmField
    val showNagramSettings = addConfig("OEGeneralShowNagramSettings", ConfigItem.configTypeBool, false)

    @JvmStatic
    fun showNagramSettings(): Boolean {
        loadConfig(false)
        return showNagramSettings.Bool()
    }

    @JvmField
    val crashReports = addConfig("OEGeneralCrashReports", ConfigItem.configTypeBool, false)

    @JvmField
    val contentCapture = addConfig("OEGeneralContentCapture", ConfigItem.configTypeBool, false)

    @JvmStatic
    fun contentCapture(): Boolean {
        loadConfig(false)
        return contentCapture.Bool()
    }

    @JvmStatic
    fun crashReports(): Boolean {
        loadConfig(false)
        return crashReports.Bool()
    }

    /**
     * «Не блюрить фото/видео»: фото и видео, отправленные со спойлером, рисуются
     * сразу — без размытия и без первого нажатия, которое только раскрывает
     * спойлер.
     *
     * Флаг проверяет [org.telegram.messenger.MessageObject.hasMediaSpoilers], а через
     * него — чат, сетка «Общих медиа», превью в списке чатов и уведомления, так что
     * одного переключателя достаточно для всех мест.
     */
    @JvmField
    val noBlurMedia = addConfig("OEGeneralNoBlurMedia", ConfigItem.configTypeBool, false)

    @JvmStatic
    fun noBlurMedia(): Boolean {
        // Без loadConfig: метод вызывается из MessageObject.hasMediaSpoilers на
        // каждой отрисовке каждого медиа-пузыря. Значение загружает init() из
        // ApplicationLoader, а переключатель пишет его напрямую — как NekoConfig.
        return noBlurMedia.Bool()
    }

    private fun addConfig(key: String, type: Int, defaultValue: Any?): ConfigItem {
        val item = ConfigItem(key, type, defaultValue)
        configs.add(item)
        return item
    }

    @JvmStatic
    fun init() {
        loadConfig(false)
    }

    @JvmStatic
    fun loadConfig(force: Boolean) {
        synchronized(sync) {
            if (configLoaded && !force) return
            if (ApplicationLoader.applicationContext == null) return
            val preferences = getPreferences()
            for (item in configs) {
                try {
                    when (item.type) {
                        ConfigItem.configTypeBool ->
                            item.value = preferences.getBoolean(item.key, item.defaultValue as Boolean)

                        ConfigItem.configTypeInt ->
                            item.value = preferences.getInt(item.key, item.defaultValue as Int)

                        ConfigItem.configTypeLong ->
                            item.value = preferences.getLong(item.key, item.defaultValue as Long)

                        ConfigItem.configTypeFloat ->
                            item.value = preferences.getFloat(item.key, item.defaultValue as Float)

                        ConfigItem.configTypeString ->
                            item.value = preferences.getString(item.key, item.defaultValue as String?)
                    }
                } catch (e: Exception) {
                    FileLog.e(e)
                }
            }
            // Older test builds used the dedicated-account flag as the master switch for Always ask.
            if (botPrivacyAlwaysAsk.Bool() && botPrivacyEnabled.Bool()) {
                botPrivacyEnabled.setConfigBool(false)
            }
            configLoaded = true
        }
        migrateLegacyKeys()
    }

    private fun migrateLegacyKeys() {
        if (getPreferences().getBoolean("enhancedFileLoader", false)) {
            NekoConfig.enhancedFileLoader.setConfigBool(false)
            if (downloadSpeedBoost.Int() == 0) {
                downloadSpeedBoost.setConfigInt(1)
            }
        }
        if (NaConfig.disableCrashlyticsCollection.Bool()) {
            crashReports.setConfigBool(false)
            NaConfig.disableCrashlyticsCollection.setConfigBool(false)
        }
        if (showNagramSettings.Bool()) {
            showNagramSettings.setConfigBool(false)
        }
    }

    /** Сбрасывает настройки этих экранов к значениям по умолчанию. */
    @JvmStatic
    fun reset() {
        synchronized(sync) {
            val editor = getPreferences().edit()
            for (item in configs) {
                editor.remove(item.key)
                item.value = item.defaultValue
            }
            editor.apply()
        }
    }
}
