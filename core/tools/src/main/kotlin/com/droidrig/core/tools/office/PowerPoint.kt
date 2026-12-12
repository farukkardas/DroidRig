package com.droidrig.core.tools.office

import com.droidrig.core.model.DocumentSpec

private const val ns = """xmlns:p="$PRES_NS" xmlns:a="$DRAW_NS" xmlns:r="$DOC_NS" """
private const val group = """<p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>"""
private const val blank = "<p:cSld><p:spTree>$group</p:spTree></p:cSld>"
private const val master = "ppt/slideMasters/slideMaster1.xml"
private const val layout = "ppt/slideLayouts/slideLayout1.xml"

internal fun OfficePackage.powerPoint(spec: DocumentSpec) {
    val slides = spec.content.split(Regex("(?m)^---[ \\t]*$")).map { it.trim() }.filter(String::isNotEmpty)
    require(slides.size in 1..40) { "Provide between 1 and 40 slides." }
    val file = "ppt/presentation.xml"
    relations("", "officeDocument" to file)
    val links = slides.indices.map { "slide" to "slides/slide${it + 1}.xml" }
    relations(file, "slideMaster" to "slideMasters/slideMaster1.xml", *links.toTypedArray())
    part(file, "presentationml.presentation.main", buildString {
        append("""<p:presentation $ns><p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rId1"/></p:sldMasterIdLst><p:sldIdLst>""")
        slides.indices.forEach { append("""<p:sldId id="${it + 256}" r:id="rId${it + 2}"/>""") }
        append("""</p:sldIdLst><p:sldSz cx="12192000" cy="6858000"/><p:notesSz cx="6858000" cy="9144000"/></p:presentation>""")
    })
    relations(master, "slideLayout" to "../slideLayouts/slideLayout1.xml", "theme" to "../theme/theme1.xml")
    relations(layout, "slideMaster" to "../slideMasters/slideMaster1.xml")
    part(master, "presentationml.slideMaster", """
        <p:sldMaster $ns>$blank
        <p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/>
        <p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rId1"/></p:sldLayoutIdLst>
        </p:sldMaster>""".trimIndent())
    part(layout, "presentationml.slideLayout", """<p:sldLayout $ns type="blank">$blank</p:sldLayout>""")
    part("ppt/theme/theme1.xml", "theme", theme())
    slides.forEachIndexed { index, slide ->
        val lines = slide.lines().map { it.trimStart('#', ' ') }.filter(String::isNotBlank)
        require(lines.size in 1..9 && lines.first().length <= 100 && slide.length <= 700) {
            "Shorten slide ${index + 1} to a heading and at most 8 short lines, up to 700 characters total."
        }
        val path = "ppt/slides/slide${index + 1}.xml"
        relations(path, "slideLayout" to "../slideLayouts/slideLayout1.xml")
        part(path, "presentationml.slide", buildString {
            append("""<p:sld $ns><p:cSld><p:bg><p:bgPr><a:solidFill><a:srgbClr val="F6F8FB"/></a:solidFill></p:bgPr></p:bg><p:spTree>$group""")
            textBox(2, 310000, 420000, listOf("${index + 1} / ${slides.size}     " + spec.title), 1150, "16665F")
            textBox(3, 920000, 1550000, lines.take(1), if (lines.first().length > 50) 2700 else 3600, "183859")
            if (lines.size > 1) {
                val size = if (slide.length > 380 || lines.size > 6) 1650 else 2150
                textBox(4, 2540000, 3870000, lines.drop(1), size, "28384B")
            }
            append("</p:spTree></p:cSld></p:sld>")
        })
    }
}

private fun StringBuilder.textBox(id: Int, y: Int, height: Int, lines: List<String>, size: Int, color: String) {
    append("""<p:sp><p:nvSpPr><p:cNvPr id="$id" name="Text $id"/><p:cNvSpPr txBox="1"/><p:nvPr/></p:nvSpPr>
        <p:spPr><a:xfrm><a:off x="720000" y="$y"/><a:ext cx="10752000" cy="$height"/></a:xfrm>
        <a:prstGeom prst="rect"><a:avLst/></a:prstGeom><a:noFill/></p:spPr>
        <p:txBody><a:bodyPr wrap="square"><a:normAutofit/></a:bodyPr><a:lstStyle/>""")
    for (line in lines) {
        val rtl = isRtl(line)
        append("""<a:p><a:pPr algn="${if (rtl) "r" else "l"}" rtl="$rtl"><a:spcAft><a:spcPts val="650"/></a:spcAft></a:pPr>
            <a:r><a:rPr sz="$size" b="${id != 4}"><a:solidFill><a:srgbClr val="$color"/></a:solidFill>
            <a:latin typeface="Aptos"/></a:rPr><a:t>${line.xml()}</a:t></a:r></a:p>""")
    }
    append("</p:txBody></p:sp>")
}

private fun theme(): String = buildString {
    append("""<a:theme xmlns:a="$DRAW_NS" name="Paper"><a:themeElements><a:clrScheme name="Paper">""")
    val keys = listOf("dk1","lt1","dk2","lt2","accent1","accent2","accent3","accent4","accent5","accent6","hlink","folHlink")
    val palette = listOf("151D24","FFFFFF","183859","F6F8FB","16665F","245797","935326","7166A0","3B7780","AD4754","215FA0","704E8F")
    keys.zip(palette).forEach { (k,c) -> append("""<a:$k><a:srgbClr val="$c"/></a:$k>""") }
    append("""</a:clrScheme><a:fontScheme name="Aptos">""")
    for (kind in listOf("majorFont", "minorFont")) {
        append("""<a:$kind><a:latin typeface="Aptos"/><a:ea typeface=""/><a:cs typeface=""/></a:$kind>""")
    }
    val fill = """<a:solidFill><a:schemeClr val="phClr"/></a:solidFill>"""
    append("""</a:fontScheme><a:fmtScheme name="Paper"><a:fillStyleLst>${fill.repeat(3)}</a:fillStyleLst><a:lnStyleLst>""")
    repeat(3) { append("""<a:ln w="${(it+1)*12700}">$fill</a:ln>""") }
    append("</a:lnStyleLst><a:effectStyleLst>")
    repeat(3) { append("<a:effectStyle><a:effectLst/></a:effectStyle>") }
    append("</a:effectStyleLst><a:bgFillStyleLst>${fill.repeat(3)}</a:bgFillStyleLst></a:fmtScheme></a:themeElements></a:theme>")
}
