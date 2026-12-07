package com.erikraft.tool.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.max

private const val MAX_VISIBLE_CELLS = 1_024
private val DoneGreen = Color(0xFF39FF14)
private val RetryAmber = Color(0xFFFFB020)
private val FailedRed = Color(0xFFFF3B30)

/**
 * The Progress Grid: one square per chunk (up to 8 MiB each). Very large downloads are
 * aggregated in groups so the grid stays bounded, while the underlying engine still tracks
 * every chunk individually.
 */
@Composable
fun ChunkProgressGrid(
    state: ChunkedDownloadState,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val chunks = state.chunks
    val groupSize = if (chunks.isEmpty()) 1 else max(1, (chunks.size + MAX_VISIBLE_CELLS - 1) / MAX_VISIBLE_CELLS)
    val cells = if (chunks.isEmpty()) {
        emptyList()
    } else {
        chunks.chunked(groupSize).map { group -> aggregate(group) }
    }

    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${state.completedChunks}/${chunks.size} chunks",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Text(
                if (state.totalBytes > 0) {
                    "${formatChunkedBytes(state.downloadedBytes)} / ${formatChunkedBytes(state.totalBytes)}"
                } else {
                    formatChunkedBytes(state.downloadedBytes)
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(6.dp))
        if (cells.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(90.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    state.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                itemsIndexed(cells) { index, cell ->
                    val color = when (cell) {
                        CellStatus.DONE -> DoneGreen
                        CellStatus.DOWNLOADING -> accent
                        CellStatus.RETRYING -> RetryAmber
                        CellStatus.FAILED -> FailedRed
                        CellStatus.PENDING -> MaterialTheme.colorScheme.surfaceContainerHighest
                    }
                    // Shape is a non-colour cue: failed cells are round, retrying cells are cut.
                    val shape: Shape = when (cell) {
                        CellStatus.FAILED -> CircleShape
                        CellStatus.RETRYING -> RoundedCornerShape(topStart = 6.dp, bottomEnd = 6.dp)
                        else -> RoundedCornerShape(2.dp)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .background(color, shape)
                            .semantics { contentDescription = "Chunk $index: ${cellLabel(cell)}" },
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { state.overallFraction },
            modifier = Modifier.fillMaxWidth(),
            color = accent,
            trackColor = accent.copy(alpha = 0.16f),
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                buildString {
                    append(state.message)
                    if (state.bytesPerSecond > 0) append(" · ${formatChunkedBytes(state.bytesPerSecond)}/s")
                    if (state.activeStreams > 0) append(" · ${state.activeStreams} streams")
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${(state.overallFraction * 100).toInt()}%",
                style = MaterialTheme.typography.labelMedium,
                color = accent,
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LegendDot("Pendente", MaterialTheme.colorScheme.surfaceContainerHighest)
            LegendDot("Ativo", accent)
            LegendDot("Feito", DoneGreen)
            LegendDot("Falhou", FailedRed)
        }
        Spacer(Modifier.height(6.dp))
        // Accessible grouped status: reports the same information without relying on colour.
        Text(
            "Grupos — feitos: ${cells.count { it == CellStatus.DONE }} · " +
                "ativos: ${cells.count { it == CellStatus.DOWNLOADING }} · " +
                "tentando: ${cells.count { it == CellStatus.RETRYING }} · " +
                "falhas: ${cells.count { it == CellStatus.FAILED }} · " +
                "pendentes: ${cells.count { it == CellStatus.PENDING }}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun cellLabel(status: CellStatus): String = when (status) {
    CellStatus.PENDING -> "pendente"
    CellStatus.DOWNLOADING -> "ativo"
    CellStatus.RETRYING -> "tentando novamente"
    CellStatus.DONE -> "concluído"
    CellStatus.FAILED -> "falhou"
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(7.dp).background(color, CircleShape))
        Spacer(Modifier.size(4.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private enum class CellStatus { PENDING, DOWNLOADING, RETRYING, DONE, FAILED }

private fun aggregate(group: List<ChunkProgress>): CellStatus {
    if (group.all { it.status == ChunkStatus.DONE }) return CellStatus.DONE
    if (group.any { it.status == ChunkStatus.FAILED }) return CellStatus.FAILED
    if (group.any { it.status == ChunkStatus.DOWNLOADING }) return CellStatus.DOWNLOADING
    if (group.any { it.status == ChunkStatus.RETRYING }) return CellStatus.RETRYING
    return CellStatus.PENDING
}

fun formatChunkedBytes(bytes: Long): String {
    if (bytes < 0) return "—"
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    return String.format(java.util.Locale.getDefault(), "%.1f %s", value, units[index])
}
