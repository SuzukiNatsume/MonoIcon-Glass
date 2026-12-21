package io.github.suzukinatsume.monoiconglass.hook

import io.github.suzukinatsume.monoiconglass.hook.SettingsTargets.Page

/**
 * Exact row labels within each target Settings page, mapped to the baked original-artwork asset ID.
 * Unknown rows always retain their own artwork.
 */
internal object MenuCatalog {
    private fun rows(vararg groups: String) = buildMap {
        for (group in groups) {
            val fields = group.split('|')
            for (label in fields.drop(1)) put(label.lowercase(), fields.first())
        }
    }

    val pages = mapOf(
        Page.HOME to rows(
            "HOME_phone|My device|我的设备|About phone",
            "HOME_wifi|WLAN|Wi-Fi",
            "HOME_bt|Bluetooth|蓝牙",
            "HOME_sim|Mobile networks|移动网络|SIM cards & mobile networks",
            "HOME_link|Interconnectivity|互联互通",
            "HOME_morelink|More connectivity options|更多连接方式",
            "HOME_globe|VPN",
            "HOME_spark|Xiaomi HyperAI|小米澎湃AI|小爱同学|Xiaomi HyperOS AI",
            "HOME_brush|Personalization|个性化|壁纸与个性化",
            "HOME_lock|Lock screen|锁屏",
            "HOME_bell|Notifications & status bar|通知与状态栏",
            "HOME_home|Home screen|桌面",
            "HOME_sun|Display & brightness|显示与亮度",
            "HOME_sound|Sound & touch|声音与触感",
            "HOME_finger|Fingerprints, face data, and screen lock|Fingerprints, face unlock, and screen lock|指纹、面部与密码|指纹、面部和锁屏密码",
            "HOME_shield|Privacy & security|隐私与安全|Security & privacy|安全与隐私",
            "HOME_grid|Apps|应用设置|应用管理",
            "HOME_battery|Battery|省电与电池|电池",
            "HOME_clock|Healthy device usage|健康使用手机|健康使用设备",
            "HOME_access|Accessibility|无障碍|无障碍功能",
            "HOME_google|Google|Google services|Google 服务|Google服务",
            "HOME_more|Additional settings|更多设置",
            "HOME_chat|Feedback|Services & feedback|服务与反馈|用户反馈",
            "USER_person|Accounts & sync|账号与同步|小米账号和云服务",
            "USER_cloud|Xiaomi Cloud|小米云服务",
            "SECURITY_find|Location|位置信息",
            "SECURITY_sos|Safety & emergency|安全与应急",
        ),
        Page.USER to rows(
            "USER_cloud|Xiaomi Cloud|小米云服务|云服务",
            "USER_person|Family services|家庭服务",
            "USER_find|Find device|查找设备",
        ),
        Page.SYNC to rows(
            "SYNC_image|Gallery|相册",
            "SYNC_note|Notes|笔记|便签",
            "SYNC_chat|Messages|短信",
            "SYNC_call|Call history|通话记录",
            "SECURITY_person|Contacts|联系人",
            "SYNC_cloud|Expanded cloud storage space|云空间扩容",
            "SYNC_clock|Restore deleted items|回收站",
            "SYNC_link|Automatic backups|自动备份",
            "SYNC_family|Share cloud storage with family members|家庭共享",
        ),
        Page.CUSTOM to rows(
            "CUSTOM_image|Wallpaper|Wallpapers|壁纸",
            "CUSTOM_brush|Themes|Theme|主题",
            "CUSTOM_font|Fonts|Font|字体",
            "CUSTOM_grid|Icons|图标",
            "CUSTOM_lock|Lock screen|Lock style|锁屏样式|锁屏",
            "HOME_home|Home screen|桌面",
            "CUSTOM_clock|Always-on display|息屏显示",
            "CUSTOM_bell|Always-on display notifications|息屏通知|Notification effects|通知光效",
            "CUSTOM_finger|Fingerprint|指纹|Fingerprint effects|指纹识别效果",
            "SOUND_music|Ringtones|铃声",
        ),
        Page.SOUND to rows(
            "SOUND_music|Ringtone|Phone ringtone|来电铃声",
            "SOUND_bell|Notifications|Notification sound|通知铃声",
            "SOUND_clock|Alarm|Alarm sound|闹钟铃声",
        ),
        Page.LOCK to rows(
            "LOCK_finger|Fingerprint settings|指纹设置|Fingerprints|Fingerprint unlock|指纹解锁|指纹",
            "LOCK_face|Add face data|添加面部数据|Face data|Face unlock|面部解锁|人脸解锁",
            "HOME_lock|Screen lock|锁屏密码",
            "LOCK_plus|Add|添加|Add fingerprint|添加指纹",
            "LOCK_print|Fingerprint 1|指纹 1",
        ),
        Page.HELP to rows(
            "HELP_chat|Feedback|Submit feedback|My feedback|用户反馈|我的反馈|问题反馈",
            "HELP_more|Repair progress|维修进度",
            "HELP_call|After-sales services|售后服务|Customer service|联系客服|在线客服",
        ),
        Page.SECURITY to rows(
            // Privacy tab
            "SECURITY_find|Location|位置信息",
            "SECURITY_camera|Access camera|访问相机|相机",
            "SECURITY_mic|Microphone|麦克风",
            "SECURITY_image|Photos and videos|照片和视频",
            "SECURITY_music|Music and audio|音乐和音频",
            "SECURITY_note|Files and documents|文件和文档",
            "SECURITY_chat|Messages|短信",
            "SECURITY_call|Phone|电话",
            "SECURITY_person|Contacts|联系人",
            "SECURITY_history|Call history|通话记录",
            "SECURITY_clock|Calendar|日历",
            "SECURITY_record|Recordings|录音|录音机",
            "SECURITY_notes|Notes|笔记|便签",
            "SECURITY_activity|Health and activity|运动健康|身体活动|健康与活动",
            "SECURITY_bt|Nearby devices|附近的设备",
            "SECURITY_link|Interconnectivity|互联互通|互联权限",
            "SECURITY_other|Other permissions|其他权限|其他权限管理",
            // Security tab
            "SECURITY_finddev|Find device|查找设备",
            "SECURITY_shutdown|Shutdown confirmation|关机验证密码|关机验证",
            "SECURITY_sim|SIM security|SIM卡安全设置|SIM卡安全保护|SIM卡保护|SIM 卡安全",
            "SECURITY_blocklist|Blocklist|骚扰拦截",
            "SECURITY_protect|Mi Protect|安全守护|小米安全守护",
            "SECURITY_antifraud|Anti-fraud protection|电诈防护|电诈保护",
            "SECURITY_payment|Payment security check|支付安全检测",
            "SECURITY_motion|Motion sickness relief|晕车缓解",
            "SECURITY_sos|Emergency SOS|SOS紧急求助|紧急求助",
            "SECURITY_quake|Earthquake warning|地震预警|地震预警服务",
            "SECURITY_disaster|Disaster warning|自然灾害预警|灾害预警",
            "SECURITY_smarthome|Alerts from smart home devices|智能家居设备报警",
            "SECURITY_medical|Medical card|医疗急救卡|医疗急救信息",
            "SECURITY_contacts|Emergency contacts|紧急联系人",
        ),
        Page.USAGE to rows(
            "USAGE_clock|Today's screen time|今日屏幕时间|Screen time|屏幕时间|Device usage limits|设备使用限制|每日可用时长",
            "USAGE_eye|Today's screen viewing|今日用眼|Eye health|用眼健康|Visual health",
        ),
    )

    fun ringtone(card: String): String? = when (card) {
        "ringtone_notification" -> "SOUND_bell"
        "ringtone_call" -> "SOUND_music"
        "ringtone_alarm" -> "SOUND_clock"
        else -> null
    }

    fun lookup(page: Page, title: String) = pages[page]?.get(title.trim().lowercase())
}
