package com.pridefulapps.ads.sample

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.pridefulapps.ads.NativeAdManager
import com.pridefulapps.ads.sample.databinding.ActivityListBinding
import com.pridefulapps.ads.sample.databinding.RowAdBinding
import com.pridefulapps.ads.sample.databinding.RowTextBinding

class ListActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityListBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars()

        val adapter = RowsAdapter(this)
        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = adapter
        adapter.submitList(
            (1..ROWS).map { if (it % AD_EVERY == 0) Row.Ad("ad_$it") else Row.Text(getString(R.string.list_row, it)) },
        )
    }

    private companion object {
        const val ROWS = 60
        const val AD_EVERY = 10
    }
}

sealed interface Row {
    data class Text(val text: String) : Row
    data class Ad(val key: String) : Row
}

private class RowsAdapter(
    private val activity: ComponentActivity,
) : ListAdapter<Row, RecyclerView.ViewHolder>(RowDiff) {

    private class TextHolder(val binding: RowTextBinding) : RecyclerView.ViewHolder(binding.root)
    private class AdHolder(val binding: RowAdBinding) : RecyclerView.ViewHolder(binding.root)

    override fun getItemViewType(position: Int): Int = if (getItem(position) is Row.Ad) TYPE_AD else TYPE_TEXT

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_AD) {
            AdHolder(RowAdBinding.inflate(inflater, parent, false))
        } else {
            TextHolder(RowTextBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val row = getItem(position)
        if (holder is TextHolder && row is Row.Text) holder.binding.rowText.text = row.text
        if (holder is AdHolder && row is Row.Ad) {
            NativeAdManager.showInList(activity, holder.binding.rowAd, row.key, "list")
        }
    }

    private companion object {
        const val TYPE_TEXT = 0
        const val TYPE_AD = 1
    }
}

private object RowDiff : DiffUtil.ItemCallback<Row>() {
    override fun areItemsTheSame(oldItem: Row, newItem: Row): Boolean = oldItem == newItem
    override fun areContentsTheSame(oldItem: Row, newItem: Row): Boolean = oldItem == newItem
}
