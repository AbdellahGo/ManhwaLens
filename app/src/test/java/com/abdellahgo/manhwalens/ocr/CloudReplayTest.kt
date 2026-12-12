package com.abdellahgo.manhwalens.ocr

import java.io.File

import org.junit.Assume.assumeTrue
import org.junit.Test

class CloudReplayTest {
    @Test fun replayLocalBenchmark() {
        val dir = File("../dist/hybrid")
        val input = File(dir, "geometry.tsv")
        assumeTrue(input.exists())
        File(dir,"members.tsv").printWriter().use { output ->
            input.readLines().groupBy { it.substringBefore('\t') }.forEach { (page, rows) ->
                val size = rows.first().split('\t').takeLast(2).map(String::toInt)
                val blocks = rows.map {
                    val cols = it.split('\t')
                    val box = PixelBounds(cols[1].toInt(),cols[2].toInt(),cols[3].toInt(),cols[4].toInt())
                    OcrBlock(cols[5], box, listOf(OcrLine(cols[5], box)))
                }
                val result = OcrResult("",blocks,size[0],size[1],0,engine="OCR.space")
                val groups = classifyDialogues(groupDialogues(result),size[0],size[1])
                for ((dialogue,kind) in groups) {
                    val ids = dialogue.lines.joinToString(",") { line -> blocks.indexOfFirst { it.lines.single() === line }.toString() }
                    output.println("$page\t$kind\t$ids")
                }
            }
        }
    }
}
