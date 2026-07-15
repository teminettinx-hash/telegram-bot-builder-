package com.botbuilder.app.ui.replies

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.botbuilder.app.data.local.AppDatabase
import com.botbuilder.app.data.local.MatchType
import com.botbuilder.app.data.local.ReplyRule
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Screen where the user adds "if someone says X, reply with Y" rules. No layout XML —
 *  built programmatically here to keep this self-contained and easy to drop into the project. */
class AutoRepliesActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private lateinit var adapter: ReplyAdapter
    private lateinit var emptyView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = AppDatabase.getInstance(applicationContext)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFFEDEEF7.toInt())
        }

        val padding = dp(20)

        val title = TextView(this).apply {
            text = "Auto Replies"
            textSize = 24f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(0xFF1D1D2B.toInt())
            setPadding(padding, dp(24), padding, dp(4))
        }

        val subtitle = TextView(this).apply {
            text = "Set what your bot says when someone sends a message"
            textSize = 13f
            setTextColor(0xFF6E6E82.toInt())
            setPadding(padding, 0, padding, dp(12))
        }

        val addButton = Button(this).apply {
            text = "+ Add reply"
            setPadding(padding, dp(8), padding, dp(8))
            setOnClickListener { showAddEditDialog(null) }
        }
        val addButtonWrap = LinearLayout(this).apply {
            setPadding(padding, 0, padding, dp(12))
            addView(addButton)
        }

        emptyView = TextView(this).apply {
            text = "No replies yet. Tap \"+ Add reply\" to create your first one — " +
                    "for example, keyword \"hello\" → answer \"Hi! Welcome.\""
            textSize = 14f
            setTextColor(0xFF6E6E82.toInt())
            setPadding(padding, dp(12), padding, dp(12))
            visibility = View.GONE
        }

        val recyclerView = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@AutoRepliesActivity)
            setPadding(padding, 0, padding, padding)
            clipToPadding = false
        }

        adapter = ReplyAdapter(
            onEdit = { rule -> showAddEditDialog(rule) },
            onDelete = { rule -> deleteRule(rule) }
        )
        recyclerView.adapter = adapter

        root.addView(title)
        root.addView(subtitle)
        root.addView(addButtonWrap)
        root.addView(emptyView)
        root.addView(recyclerView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))

        setContentView(root)

        lifecycleScope.launch {
            db.replyRuleDao().observeAll().collectLatest { rules ->
                adapter.submitList(rules)
                emptyView.visibility = if (rules.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun showAddEditDialog(existing: ReplyRule?) {
        val context = this
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(8))
        }

        val labelInput = EditText(context).apply {
            hint = "Label (e.g. Pricing)"
            setText(existing?.label ?: "")
        }
        val keywordsInput = EditText(context).apply {
            hint = "Keywords, separated by commas (e.g. price, cost, how much)"
            setText(existing?.keywordList()?.joinToString(", ") ?: "")
        }
        val answerInput = EditText(context).apply {
            hint = "What the bot should reply"
            minLines = 2
            setText(existing?.answer ?: "")
        }

        val matchTypeSpinner = Spinner(context).apply {
            adapter = ArrayAdapter(
                context, android.R.layout.simple_spinner_dropdown_item,
                listOf("Contains keyword", "Exact match", "Starts with", "Ends with")
            )
            setSelection(
                when (existing?.matchType) {
                    MatchType.EXACT -> 1
                    MatchType.STARTS_WITH -> 2
                    MatchType.ENDS_WITH -> 3
                    else -> 0
                }
            )
        }

        val caseSensitiveCheck = CheckBox(context).apply {
            text = "Case sensitive"
            isChecked = existing?.caseSensitive ?: false
        }

        listOf(labelInput, keywordsInput, answerInput).forEach {
            it.setPadding(0, dp(8), 0, dp(8))
            container.addView(it)
        }
        container.addView(matchTypeSpinner)
        container.addView(caseSensitiveCheck)

        AlertDialog.Builder(context)
            .setTitle(if (existing == null) "Add reply" else "Edit reply")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                val label = labelInput.text.toString().trim()
                val keywords = keywordsInput.text.toString()
                    .split(",")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString("|")
                val answer = answerInput.text.toString().trim()

                if (label.isEmpty() || keywords.isEmpty() || answer.isEmpty()) {
                    Toast.makeText(context, "Fill in label, at least one keyword, and an answer", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }

                val matchType = when (matchTypeSpinner.selectedItemPosition) {
                    1 -> MatchType.EXACT
                    2 -> MatchType.STARTS_WITH
                    3 -> MatchType.ENDS_WITH
                    else -> MatchType.CONTAINS
                }

                val rule = ReplyRule(
                    id = existing?.id ?: 0,
                    label = label,
                    keywords = keywords,
                    answer = answer,
                    matchType = matchType,
                    caseSensitive = caseSensitiveCheck.isChecked,
                    priority = existing?.priority ?: 0
                )

                lifecycleScope.launch { db.replyRuleDao().upsert(rule) }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun deleteRule(rule: ReplyRule) {
        AlertDialog.Builder(this)
            .setTitle("Delete this reply?")
            .setMessage("\"${rule.label}\" will be removed.")
            .setPositiveButton("Delete") { _, _ ->
                lifecycleScope.launch { db.replyRuleDao().delete(rule) }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}

private class ReplyAdapter(
    private val onEdit: (ReplyRule) -> Unit,
    private val onDelete: (ReplyRule) -> Unit
) : RecyclerView.Adapter<ReplyAdapter.ViewHolder>() {

    private var items: List<ReplyRule> = emptyList()

    fun submitList(newItems: List<ReplyRule>) {
        items = newItems
        notifyDataSetChanged()
    }

    class ViewHolder(val root: LinearLayout, val label: TextView, val detail: TextView) :
        RecyclerView.ViewHolder(root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val ctx = parent.context
        val density = ctx.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setBackgroundColor(0xB8FFFFFF.toInt())
            layoutParams = RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT
            ).also { it.bottomMargin = dp(12) }
        }
        val label = TextView(ctx).apply {
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(0xFF1D1D2B.toInt())
        }
        val detail = TextView(ctx).apply {
            textSize = 13f
            setTextColor(0xFF6E6E82.toInt())
            setPadding(0, dp(4), 0, 0)
        }
        card.addView(label)
        card.addView(detail)
        return ViewHolder(card, label, detail)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val rule = items[position]
        holder.label.text = rule.label
        holder.detail.text = "Triggers: ${rule.keywordList().joinToString(", ")}\n→ ${rule.answer}"
        holder.root.setOnClickListener { onEdit(rule) }
        holder.root.setOnLongClickListener { onDelete(rule); true }
    }

    override fun getItemCount(): Int = items.size
}
