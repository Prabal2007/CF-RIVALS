package com.example.cfrivals.Adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.cfrivals.Models.Problem
import com.example.cfrivals.Fragments.openCodeforcesProblem
import com.example.cfrivals.R
import com.example.cfrivals.databinding.ItemProblemBinding

class ProblemAdapter(private val prblms: List<Problem>, private val showId: Boolean = false) :
    RecyclerView.Adapter<ProblemAdapter.ViewHolder>() {

        class ViewHolder(val binding: ItemProblemBinding) : RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val binding = ItemProblemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return ViewHolder(binding)
        }

        override fun onBindViewHolder(holder: ViewHolder, pos: Int) {
            val prblm = prblms[pos]
            holder.binding.txtPrblmName.text = "${prblm.index}. ${prblm.name}"
            val context = holder.itemView.context
            val rating = prblm.rating?.let { context.getString(R.string.progress_rating, it) }
                ?: context.getString(R.string.progress_unrated)
            val identity = context.getString(R.string.weekly_problem_id, prblm.contestId, prblm.index, rating)
            holder.binding.txtPrblmRating.text = if (showId) identity else rating
            holder.itemView.contentDescription = context.getString(R.string.weekly_open_problem, identity, prblm.name)
            holder.itemView.setOnClickListener { context.openCodeforcesProblem(prblm.contestId, prblm.index) }
        }

    override fun getItemCount() = prblms.size
}