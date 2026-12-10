package com.paceandreset.app.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.paceandreset.app.R
import com.paceandreset.app.databinding.ItemRunBinding
import com.paceandreset.app.net.RunDto

/** Renders runs in the History list. Pace is derived here (min/km), not stored. */
class RunAdapter(private var runs: List<RunDto> = emptyList()) :
    RecyclerView.Adapter<RunAdapter.RunViewHolder>() {

    fun submit(newRuns: List<RunDto>) {
        runs = newRuns
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RunViewHolder {
        val binding = ItemRunBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return RunViewHolder(binding)
    }

    override fun onBindViewHolder(holder: RunViewHolder, position: Int) =
        holder.bind(runs[position])

    override fun getItemCount(): Int = runs.size

    class RunViewHolder(private val binding: ItemRunBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(run: RunDto) {
            val ctx = binding.root.context
            binding.dateText.text = run.date
            binding.distanceText.text =
                ctx.getString(R.string.run_distance_fmt, run.distanceKm)
            binding.durationText.text =
                ctx.getString(R.string.run_duration_fmt, run.durationMin)
            binding.paceText.text =
                ctx.getString(R.string.run_pace_fmt, derivePace(run.distanceKm, run.durationMin))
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
