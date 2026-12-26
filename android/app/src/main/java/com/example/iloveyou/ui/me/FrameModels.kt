@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.example.iloveyou.ui.me

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import org.json.JSONObject

/** Artistic offsets, -100..100. The original landmarks and measurements never leave the editor. */
@Serializable
data class FineFace(
    val faceWidth: Int = 0, val jaw: Int = 0, val chin: Int = 0,
    val eyeSize: Int = 0, val eyeOpen: Int = 0, val eyeGap: Int = 0, val eyeTilt: Int = 0,
    val browHeight: Int = 0, val browTilt: Int = 0,
    val noseWidth: Int = 0, val noseLength: Int = 0, val mouthWidth: Int = 0, val lip: Int = 0
)

/** Stylized crown, eight widths on each side and seven depths above the brows, each 0..100. */
@Serializable
data class HairShape(
    val crown: Int, val left: List<Int>, val right: List<Int>, val fringe: List<Int>
)

@Serializable
data class Look(
    val version:Int = 1,
    val style:String = "illustration",
    val face:Int = 0, val eyes:Int = 0, val brows:Int = 0, val hair:Int = 0, val expression:Int = 0,
    val skin:Int = 0, val hairColor:Int = 0, val heightStep:Int = 3, val widthStep:Int = 3,
    val top:Int = 0, val bottom:Int = 0, val jacket:Int = 0, val shoes:Int = 0, val hat:Int = 0,
    val glasses:Int = 0, val color:Int = 0, val pantsColor:Int = 0,
    val prop:String = "", val propTagId:String = "", val emoji:String = "🐰",
    // Legacy servers reject unknown keys. Keep untouched v1 records byte-for-field compatible.
    @EncodeDefault(EncodeDefault.Mode.NEVER) val fine: FineFace? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val locks: HairShape? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val skinRgb: Int? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val hairRgb: Int? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val topRgb: Int? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val motif: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val pose: Int = 0
) {
    internal fun upgraded(): Look {
        val extended = fine != null || locks != null || skinRgb != null || hairRgb != null ||
            topRgb != null || motif.isNotEmpty() || pose != 0
        return if (version == 1 && extended) copy(version = 2) else this
    }

    /** The same feature selections with just the legacy part shapes and swatches. */
    internal fun basicFeatures() = copy(fine = null, locks = null, skinRgb = null, hairRgb = null)
}

// Applying or naming an outfit must never copy a person's face, pose or references to tags.
internal fun Look.wearing(item: Look, withAccessories: Boolean = true) = copy(
    top = item.top, bottom = item.bottom, jacket = item.jacket, shoes = item.shoes, hat = item.hat,
    color = item.color, pantsColor = item.pantsColor, topRgb = item.topRgb,
    motif = if (withAccessories) item.motif else motif,
    glasses = if (withAccessories) item.glasses else glasses,
    prop = if (withAccessories) item.prop else prop,
    propTagId = if (withAccessories && item.prop != prop) "" else propTagId
).upgraded()

@Serializable
data class FrameTag(
    val id:String, val label:String, val category:String="custom",
    val source:String="custom", val perspective:String="self", val pinned:Boolean=false,
    val topic:String="", val axis:String="", val side:String="", val note:String="", val quizVersion:Int=0
)

internal val frameJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

@Serializable
internal data class Extras(
    val revision:Long = 0, val avatar:Look? = null, val wardrobe:Map<String,Look> = emptyMap(),
    val tags:List<FrameTag> = emptyList(), val inspiration:Boolean = false
) {
    fun request() = JSONObject(frameJson.encodeToString(this)).apply {
        remove("revision")
        put("base_revision",revision)
    }

    fun look(profile:JSONObject, mine:Boolean, ideal:Boolean):Look {
        if (avatar != null) return avatar
        val colors = listOf("朱砂","松青","琥珀","藤紫","天青","墨色")
        val outfit = colors.indexOf(profile.optString("outfit")).takeIf { it>=0 } ?: if (mine) 0 else 1
        return Look(style="emoji",color=outfit,pantsColor=outfit,top=3,
            emoji=profile.optString("emoji").ifBlank { if(mine) "🐰" else if(ideal) "🦊" else "🐱" })
    }
}

@Serializable
internal data class Practice(
    val id:Long, val title:String, val steps:List<String> = emptyList(),
    val start:Int, val current:Int, val target:Int, val observed:Int?=null,
    val paused:Boolean, val revision:Long, @SerialName("moment_ids") val moments:List<Long> = emptyList()
)

internal fun FrameTag.peer(other: List<FrameTag>): FrameTag? {
    if (perspective == "unsure") return null
    val known = other.filter { it.perspective != "unsure" }
    return known.firstOrNull { axis.isNotBlank() && axis==it.axis && side in listOf("a","b") && it.side in listOf("a","b") }
        ?: known.firstOrNull { topic.isNotBlank() && topic==it.topic }
}

/** Compare against the editor's opening snapshot, then apply only locally changed IDs. */
internal fun Extras.reapply(local: Extras, latest: Extras): Extras? {
    fun <T : Any> Map<String,T>.applyChanges(before: Map<String,T>, edited: Map<String,T>): Map<String,T> {
        val result = toMutableMap()
        for (id in before.keys + edited.keys) {
            if (before[id] == edited[id]) continue
            val value = edited[id]
            if (value == null) result.remove(id) else result[id] = value
        }
        return result
    }
    fun List<FrameTag>.byId() = associateBy { it.id }
    val words = latest.tags.byId().applyChanges(tags.byId(), local.tags.byId()).values.toList()
    val closet = latest.wardrobe.applyChanges(wardrobe, local.wardrobe)
    if (words.size > TAG_LIMIT || words.count { it.pinned } > TAG_PIN_LIMIT ||
        words.distinctBy { it.label }.size != words.size || closet.size > 6) return null
    // Prop-only edits from the tag form should not undo a simultaneous change of clothing.
    fun Look?.withoutProp() = this?.copy(prop = "", propTagId = "")
    val chosen = when {
        local.avatar == avatar -> latest.avatar
        local.avatar != null && latest.avatar != null && local.avatar.withoutProp() == avatar.withoutProp() ->
            latest.avatar.copy(prop = local.avatar.prop, propTagId = local.avatar.propTagId)
        else -> local.avatar
    }
    val valid = chosen?.propTagId.isNullOrBlank() || words.any { it.id == chosen?.propTagId }
    return latest.copy(
        avatar = if (valid) chosen else chosen.withoutProp(), tags = words, wardrobe = closet,
        inspiration = if (local.inspiration == inspiration) latest.inspiration else local.inspiration
    )
}
