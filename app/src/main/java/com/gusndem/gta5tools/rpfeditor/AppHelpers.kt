package com.gusndem.gta5tools.rpfeditor

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale

internal class XmlTooLargeException : IllegalStateException("File terlalu besar untuk editor XML.")

internal object AppHelpers {
    const val MAX_XML_BYTES = 16 * 1024 * 1024

    fun describeError(prefix: String, e: Throwable): String {
        val detail = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
        return "$prefix: $detail"
    }

    fun formatSize(bytes: Long): String {
        if (bytes < 0) return "—"
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }

    fun cleanFileName(raw: String): String {
        val baseName = raw.substringAfterLast('/').substringAfterLast('\\').trim()
        return baseName.map { ch ->
            if (ch in "/\\:*?\"<>|" || ch.code < 32) '_' else ch
        }.joinToString("").trim().trim('.')
    }

    fun isResourceName(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase(Locale.US) in setOf("ydd", "ytd", "ymt", "yft")

    fun isXmlName(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase(Locale.US) in setOf("xml", "meta", "gxt2", "txt", "ini", "cfg", "dat", "ymt")

    fun isPlainTextName(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase(Locale.US) in setOf("dat", "txt", "ini", "cfg")

    fun isProbablyPlainText(text: String): Boolean {
        if (text.isEmpty()) return true
        val sample = text.take(4096)
        var bad = 0
        for (ch in sample) {
            val code = ch.code
            if (code == 0 || (code < 0x20 && ch != '\n' && ch != '\r' && ch != '\t')) bad++
        }
        return bad * 50 < sample.length
    }

    fun automaticAddPath(folder: String, fileName: String): String =
        if (folder.isEmpty()) fileName else "$folder/$fileName"

    fun normalizeAddPath(raw: String): String? {
        val path = raw.trim().replace('\\', '/').trim('/')
        if (path.isBlank()) return null
        val segments = path.split('/')
        if (segments.any { it.isBlank() || it == "." || it == ".." }) return null
        val cleanedSegments = segments.mapIndexed { index, segment ->
            val cleaned = cleanFileName(segment)
            if (cleaned.isBlank()) return null
            if (index == segments.lastIndex && cleaned.substringBeforeLast('.', "").isBlank()) return null
            cleaned
        }
        return cleanedSegments.joinToString("/")
    }

    fun validateNewFolderName(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == "..") return null
        if (trimmed.contains('/') || trimmed.contains('\\')) return null
        if (trimmed.any { it in ":*?\"<>|" || it.code < 32 }) return null
        return trimmed
    }

    fun sanitizePedName(raw: String): String =
        raw.trim().lowercase(Locale.US)
            .replace(Regex("[^a-z0-9_]+"), "_")
            .trim('_')
            .take(31)

    fun entryTypeLabel(name: String, kind: RpfEntryKind): String {
        if (kind == RpfEntryKind.DIRECTORY) return "FOLDER"
        val ext = name.substringAfterLast('.', "").uppercase(Locale.US)
        return when {
            ext == "RPF" -> "RPF"
            ext == "YTD" -> "YTD"
            ext == "YDD" -> "YDD"
            ext == "YFT" -> "YFT"
            ext == "YMT" -> "YMT"
            ext == "XML" || ext == "META" -> ext
            ext.isNotEmpty() -> ext
            kind == RpfEntryKind.RESOURCE -> "RES"
            else -> "BIN"
        }
    }

    fun readCapped(input: InputStream, cap: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > cap) throw XmlTooLargeException()
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    fun limitedOutput(cap: Int): Pair<ByteArrayOutputStream, OutputStream> {
        val backing = ByteArrayOutputStream()
        val limited = object : OutputStream() {
            var count = 0L
            override fun write(b: Int) {
                count++
                if (count > cap) throw XmlTooLargeException()
                backing.write(b)
            }
            override fun write(b: ByteArray, off: Int, len: Int) {
                count += len
                if (count > cap) throw XmlTooLargeException()
                backing.write(b, off, len)
            }
        }
        return backing to limited
    }

    fun textureBrief(textures: List<YtdTexInfo>): String {
        if (textures.isEmpty()) return "0 tekstur"
        val fmtCounts = textures.groupingBy { it.format.label }.eachCount()
        val top = fmtCounts.entries.sortedByDescending { it.value }
            .take(3).joinToString(", ") { "${it.key} (${it.value})" }
        return "${textures.size} tekstur: $top"
    }

    fun convertContentXml(name: String): String {
        val upper = name.uppercase(Locale.US)
        return """<?xml version="1.0" encoding="UTF-8"?>
<CDataFileMgr__ContentsOfDataFileXml>
  <disabledFiles />
  <includedXmlFiles />
  <includedDataFiles />
  <dataFiles>
    <Item>
      <filename>dlc_$name:/%PLATFORM%/models/cdimages/$name.rpf</filename>
      <fileType>RPF_FILE</fileType>
      <overlay value="false" />
      <disabled value="true" />
      <persistent value="true" />
    </Item>
    <Item>
      <filename>dlc_$name:/common/data/peds.meta</filename>
      <fileType>PED_METADATA_FILE</fileType>
      <overlay value="false" />
      <disabled value="true" />
      <persistent value="true" />
    </Item>
  </dataFiles>
  <contentChangeSets>
    <Item>
      <changeSetName>${upper}_AUTOGEN</changeSetName>
      <filesToDisable />
      <filesToEnable>
        <Item>dlc_$name:/%PLATFORM%/models/cdimages/$name.rpf</Item>
        <Item>dlc_$name:/common/data/peds.meta</Item>
      </filesToEnable>
      <txdToLoad />
      <txdToUnload />
      <residentResources />
      <unregisterResources />
    </Item>
  </contentChangeSets>
  <patchFiles />
</CDataFileMgr__ContentsOfDataFileXml>
"""
    }

    fun convertSetup2Xml(name: String): String {
        val upper = name.uppercase(Locale.US)
        return """<?xml version="1.0" encoding="UTF-8"?>
<SSetupData>
  <deviceName>dlc_$name</deviceName>
  <datFile>content.xml</datFile>
  <timeStamp>11/25/2026 12:00:00</timeStamp>
  <nameHash>$name</nameHash>
  <contentChangeSetGroups>
    <Item>
      <NameHash>GROUP_STARTUP</NameHash>
      <ContentChangeSets>
        <Item>${upper}_AUTOGEN</Item>
      </ContentChangeSets>
    </Item>
  </contentChangeSetGroups>
  <startupScript />
  <scriptCallstackSize value="0" />
  <type>EXTRACONTENT_COMPAT_PACK</type>
  <order value="30" />
  <minorOrder value="0" />
  <isLevelPack value="false" />
  <dependencyPackHash />
  <requiredVersion />
  <subPackCount value="0" />
</SSetupData>
"""
    }

    fun convertPedsMeta(name: String, female: Boolean): String {
        var meta = """<?xml version="1.0" encoding="UTF-8"?>
<CPedModelInfo__InitDataList>
   <InitDatas>
      <Item>
      <Name>$name</Name>
      <PropsName>null</PropsName>
      <ClipDictionaryName>move_f@multiplayer</ClipDictionaryName>
      <BlendShapeFileName>null</BlendShapeFileName>
      <ExpressionSetName>expr_set_mp_f_freemode_01</ExpressionSetName>
      <ExpressionDictionaryName>null</ExpressionDictionaryName>
      <ExpressionName>null</ExpressionName>
      <Pedtype>CIVFEMALE</Pedtype>
      <MovementClipSet>MOVE_F@MULTIPLAYER</MovementClipSet>
      <MovementClipSets/>
      <StrafeClipSet>MOVE_PED_STRAFING</StrafeClipSet>
      <MovementToStrafeClipSet>MOVE_PED_TO_STRAFE</MovementToStrafeClipSet>
      <InjuredStrafeClipSet>MOVE_STRAFE_INJURED</InjuredStrafeClipSet>
      <FullBodyDamageClipSet>DAM_KO</FullBodyDamageClipSet>
      <AdditiveDamageClipSet>DAM_AD</AdditiveDamageClipSet>
      <DefaultGestureClipSet>ANIM_GROUP_GESTURE_M_GENERIC</DefaultGestureClipSet>
      <FacialClipsetGroupName>facial_clipset_group_gen_male</FacialClipsetGroupName>
      <DefaultVisemeClipSet>ANIM_GROUP_VISEMES_M_LO</DefaultVisemeClipSet>
      <SidestepClipSet>CLIP_SET_ID_INVALID</SidestepClipSet>
      <PoseMatcherName>Male</PoseMatcherName>
      <PoseMatcherProneName>Male_prone</PoseMatcherProneName>
      <GetupSetHash>NMBS_SLOW_GETUPS</GetupSetHash>
      <CreatureMetadataName>null</CreatureMetadataName>
      <DecisionMakerName>Gang</DecisionMakerName>
      <MotionTaskDataSetName>STANDARD_PED</MotionTaskDataSetName>
      <DefaultTaskDataSetName>STANDARD_PED</DefaultTaskDataSetName>
      <PedCapsuleName>STANDARD_PLAYER_MALE</PedCapsuleName>
      <PedLayoutName/>
      <PedComponentSetName/>
      <PedComponentClothName/>
      <PedIKSettingsName/>
      <TaskDataName/>
      <IsStreamedGfx value="false"/>
      <AmbulanceShouldRespondTo value="true"/>
      <CanRideBikeWithNoHelmet value="false"/>
      <CanSpawnInCar value="true"/>
      <IsHeadBlendPed value="false"/>
      <bOnlyBulkyItemVariations value="false"/>
      <RelationshipGroup>AMBIENT_GANG_LOST</RelationshipGroup>
      <NavCapabilitiesName>STANDARD_PED</NavCapabilitiesName>
      <PerceptionInfo>DEFAULT_PERCEPTION</PerceptionInfo>
      <DefaultBrawlingStyle>BS_AI</DefaultBrawlingStyle>
      <DefaultUnarmedWeapon>WEAPON_UNARMED</DefaultUnarmedWeapon>
      <Personality>MP_F_Freemode</Personality>
      <CombatInfo>Gang</CombatInfo>
      <VfxInfoName>VFXPEDINFO_HUMAN_GENERIC</VfxInfoName>
      <AmbientClipsForFlee>FLEE</AmbientClipsForFlee>
      <Radio1>RADIO_GENRE_PUNK</Radio1>
      <Radio2>RADIO_GENRE_MODERN_ROCK</Radio2>
      <FUpOffset value="0.00000000"/>
      <RUpOffset value="0.00000000"/>
      <FFrontOffset value="0.00000000"/>
      <RFrontOffset value="0.14700000"/>
      <MinActivationImpulse value="20.00000000"/>
      <Stubble value="0.00000000"/>
      <HDDist value="0.00000000"/>
      <TargetingThreatModifier value="1.00000000"/>
      <KilledPerceptionRangeModifer value="-1.00000000"/>
      <Sexiness/>
      <Age value="0"/>
      <MaxPassengersInCar value="0"/>
      <ExternallyDrivenDOFs/>
      <PedVoiceGroup>SILENT_MP_PVG</PedVoiceGroup>
      <AnimalAudioObject/>
      <AbilityType>SAT_NONE</AbilityType>
      <ThermalBehaviour>TB_WARM</ThermalBehaviour>
      <SuperlodType>LODType_SuperLOD</SuperlodType>
      <ScenarioPopStreamingSlot>SCENARIO_POP_STREAMING_NORMAL</ScenarioPopStreamingSlot>
      <DefaultSpawningPreference>DSP_NORMAL</DefaultSpawningPreference>
      <DefaultRemoveRangeMultiplier value="1.00000000"/>
      <AllowCloseSpawning value="false"/>
    </Item>
   </InitDatas>
</CPedModelInfo__InitDataList>
"""
        if (!female) {
            meta = meta
                .replace("move_f@multiplayer", "move_m@multiplayer")
                .replace("expr_set_mp_f_freemode_01", "expr_set_mp_m_freemode_01")
                .replace("CIVFEMALE", "CIVMALE")
                .replace("MOVE_F@MULTIPLAYER", "MOVE_M@MULTIPLAYER")
                .replace("MP_F_Freemode", "MP_M_Freemode")
        }
        return meta
    }

    fun vehiclePaintRgb(index: Int): Int = when (index) {
        0 -> 0x0D1116; 1 -> 0x1C1E21; 2 -> 0x32383D
        3 -> 0x454B52; 4 -> 0x999DA0; 5 -> 0xC2C4C6
        6 -> 0x979A97; 7 -> 0x637380; 8 -> 0x485663
        9 -> 0x3C3F47; 10 -> 0x23292E; 11 -> 0x1D2129
        12 -> 0x13181F; 13 -> 0x121110; 14 -> 0x0F0F10
        15 -> 0x121110; 16 -> 0x1E2429; 17 -> 0x333A3C
        18 -> 0xFFCF20; 19 -> 0xF78616; 20 -> 0xE08E1A
        21 -> 0xB8642A; 22 -> 0xA77441; 23 -> 0x916532
        24 -> 0x785F33; 25 -> 0x7A5C3B; 26 -> 0x800000
        27 -> 0x6B0000; 28 -> 0x690000; 29 -> 0x380C00
        30 -> 0x611009; 31 -> 0x771E19; 32 -> 0xA51E23
        33 -> 0x8C1B1B; 34 -> 0x6F1818; 35 -> 0xDA1918
        36 -> 0xF23D1E; 37 -> 0xB6111B; 38 -> 0xF6682E
        39 -> 0xC64D2A; 40 -> 0x731A14; 41 -> 0xB84A2B
        42 -> 0xD9A679; 43 -> 0x9B8C78; 44 -> 0x755C2E
        45 -> 0x5A3E2B; 46 -> 0x2E1F18; 47 -> 0x1F2A1D
        48 -> 0x2D4226; 49 -> 0x23401D; 50 -> 0x122E1F
        51 -> 0x1E261E; 52 -> 0x2F3D29; 53 -> 0x3B4A2F
        54 -> 0x5C6B47; 55 -> 0x6B7F5E; 56 -> 0x7A8B6F
        57 -> 0x9DB08C; 58 -> 0x4A5D23; 59 -> 0x3E4A1F
        60 -> 0x2F3B4C; 61 -> 0x1E2A38; 62 -> 0x0F1E2E
        63 -> 0x1B2F4A; 64 -> 0x253D5C; 65 -> 0x2E4A6B
        66 -> 0x375A7F; 67 -> 0x4A6B8A; 68 -> 0x5C7A99
        69 -> 0x6E8CA8; 70 -> 0x1F3A5F; 71 -> 0x16283F
        72 -> 0x0E1A2B; 73 -> 0x1C4E80; 74 -> 0x2A6FA1
        75 -> 0x3A8FB7; 76 -> 0x5FB4D9; 77 -> 0x8FD0E8
        78 -> 0xB8E2F2; 79 -> 0x1A5276; 80 -> 0x154360
        81 -> 0x0B2C4A; 82 -> 0x1F618D; 83 -> 0x2E86C1
        84 -> 0x3498DB; 85 -> 0x5DADE2; 86 -> 0x85C1E9
        87 -> 0xAED6F1; 88 -> 0xD6EAF8; 89 -> 0xF9E79F
        90 -> 0xF7DC6F; 91 -> 0xF4D03F; 92 -> 0xD4AC0D
        93 -> 0xB7950B; 94 -> 0x7D6608; 95 -> 0x6E5100
        96 -> 0x5D4037; 97 -> 0x4E342E; 98 -> 0x3E2723
        99 -> 0x8D6E63; 100 -> 0xA1887F; 101 -> 0xBCAAA4
        102 -> 0xD7CCC8; 103 -> 0xEFEBE9; 104 -> 0xF5F5F5
        105 -> 0xE0E0E0; 106 -> 0xBDBDBD; 107 -> 0x9E9E9E
        108 -> 0x757575; 109 -> 0x616161; 110 -> 0x424242
        111 -> 0xF2F3F4; 112 -> 0xEAEAEA; 113 -> 0xD5CDB8
        114 -> 0xC9BFA5; 115 -> 0xB8A88F; 116 -> 0xA99B7E
        117 -> 0x8A8D8F; 118 -> 0x575961; 119 -> 0x9BA0A3
        120 -> 0xD8D8D8; 121 -> 0xE8E8E8; 122 -> 0xC0C0C0
        123 -> 0xFF8C00; 124 -> 0xFF6F00; 125 -> 0xE65100
        126 -> 0xBF360C; 127 -> 0x8D6E00; 128 -> 0x6D4C00
        129 -> 0x4A148C; 130 -> 0x6A1B9A; 131 -> 0x8E24AA
        132 -> 0xAB47BC; 133 -> 0xCE93D8; 134 -> 0xF8BBD0
        135 -> 0xF48FB1; 136 -> 0xEC407A; 137 -> 0xD81B60
        138 -> 0xAD1457; 139 -> 0x880E4F; 140 -> 0x00ACC1
        141 -> 0x0097A7; 142 -> 0x00838F; 143 -> 0x006064
        144 -> 0x26A69A; 145 -> 0x00897B; 146 -> 0x00796B
        147 -> 0x004D40; 148 -> 0x7CB342; 149 -> 0x558B2F
        150 -> 0x33691E; 151 -> 0x1B5E20; 152 -> 0x2E7D32
        153 -> 0x43A047; 154 -> 0x66BB6A; 155 -> 0xA5D6A7
        156 -> 0x9E9E9E; 157 -> 0xFFD54F; 158 -> 0xFFB300
        159 -> 0xFB8C00; 160 -> 0xF4511E
        else -> 0xB8BCC2
    }
}
