// Author: Koh Xiu Ming, Chloe Kwek

package com.paceandreset.app.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.paceandreset.app.R
import com.paceandreset.app.databinding.ItemActivityBinding
import com.paceandreset.app.net.ActivityDto
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Locale

/**
 * Renders activities (runs and sleep) in History. Tapping a row invokes onClick
 * so the screen can open the edit/delete dialog. Pace (min/km) for runs and
 * h/m for sleep are derived here for display; neither is stored.
 */
class ActivityAdapter(
    private val onClick: (ActivityDto) -> Unit
) : RecyclerView.Adapter<ActivityAdapter.ActivityViewHolder>() {

    private var items: List<ActivityDto> = emptyList()

    fun submit(newItems: List<ActivityDto>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ActivityViewHolder {
        val binding = ItemActivityBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return ActivityViewHolder(binding, onClick)
    }

    override fun onBindViewHolder(holder: ActivityViewHolder, position: Int) =
        holder.bind(items[position])

    override fun getItemCount(): Int = items.size

    class ActivityViewHolder(
        private val binding: ItemActivityBinding,
        private val onClick: (ActivityDto) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        private val displayDateFormatter =
            DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)

        private val timeFormatter =
            DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

        fun bind(item: ActivityDto) {
            val ctx = binding.root.context

            binding.dateText.text = try {
                LocalDate.parse(item.date)
                    .format(displayDateFormatter)
            } catch (_: Exception) {
                item.date
            }

            binding.root.setOnClickListener {
                onClick(item)
            }

            if (item.isRun) {
                binding.typeText.text =
                    ctx.getString(R.string.type_run)

                val distance = item.distanceKm ?: 0.0

                binding.primaryText.text =
                    ctx.getString(R.string.run_distance_fmt, distance)

                binding.secondaryText.text =
                    ctx.getString(
                        R.string.run_duration_fmt,
                        item.durationMin
                    )

                binding.tertiaryText.text =
                    ctx.getString(
                        R.string.run_pace_fmt,
                        derivePace(distance, item.durationMin)
                    )
            } else {
                binding.typeText.text =
                    ctx.getString(R.string.type_sleep)

                binding.primaryText.text =
                    ctx.getString(
                        R.string.sleep_duration_fmt,
                        item.durationMin / 60,
                        item.durationMin % 60
                    )

                binding.secondaryText.text =
                    ctx.getString(
                        R.string.run_duration_fmt,
                        item.durationMin
                    )

                binding.tertiaryText.text = ""
            }

            binding.intervalText.text = formatInterval(item)
        }

        private fun formatInterval(item: ActivityDto): String {
            if (item.startAt == null || item.endAt == null) {
                return "Time not recorded"
            }

            return try {
                val zone = ZoneId.systemDefault()

                val start = OffsetDateTime.parse(item.startAt)
                    .atZoneSameInstant(zone)

                val end = OffsetDateTime.parse(item.endAt)
                    .atZoneSameInstant(zone)

                val nextDay = if (
                    start.toLocalDate() != end.toLocalDate()
                ) {
                    " (${end.toLocalDate()})"
                } else {
                    ""
                }

                "${start.format(timeFormatter)} – " +
                        "${end.format(timeFormatter)}$nextDay"
            } catch (_: Exception) {
                "Time unavailable"
            }
        }

        /** minutes per km formatted as m:ss, or "—" when distance is zero. */
        private fun derivePace(distanceKm: Double, durationMin: Int): String {
            if (distanceKm <= 0.0) return "—"
            val paceMinPerKm = durationMin / distanceKm
            val minutes = paceMinPerKm.toInt()
            val seconds = ((paceMinPerKm - minutes) * 60).toInt()
            return "%d:%02d".format(minutes, seconds)
        }
    }
}
