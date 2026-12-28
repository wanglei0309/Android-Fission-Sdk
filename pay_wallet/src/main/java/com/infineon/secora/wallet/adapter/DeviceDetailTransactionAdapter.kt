// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: DeviceDetailTransactionAdapter.kt displays transaction details
 * such as merchant name, date, time, type, and amount.
 */
package com.infineon.secora.wallet.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.infineon.secora.wallet.R
import com.infineon.secora.wallet.databinding.ItemWalletTransactionSingleRowBinding
import com.infineon.secora.wallet.models.TransactionItem

/**
 * RecyclerView adapter used to display device transaction history.
 *
 * Every row is a transaction showing its merchant, type, date, time and amount.
 *
 * It extends [ListAdapter] to efficiently handle list updates
 * using DiffUtil, ensuring smooth UI updates during data refresh.
 */
class DeviceDetailTransactionAdapter :
    ListAdapter<TransactionItem, DeviceDetailTransactionAdapter.TransactionViewHolder>(DiffCallback()) {

    /**
     * Creates a ViewHolder for an individual transaction row.
     *
     * @param parent The parent ViewGroup.
     * @param viewType The view type provided by RecyclerView.
     * @return A ViewHolder for the transaction row.
     */
    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    ): TransactionViewHolder {
        val binding = ItemWalletTransactionSingleRowBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return TransactionViewHolder(binding)
    }

    /**
     * Binds transaction data to the corresponding ViewHolder.
     *
     * @param holder The ViewHolder displaying the transaction.
     * @param position The adapter position.
     */
    override fun onBindViewHolder(
        holder: TransactionViewHolder,
        position: Int
    ) {
        holder.bind(getItem(position))
    }

    /**
     * ViewHolder responsible for displaying individual transaction details.
     *
     * @param binding Inflated transaction row layout view binding
     */
    class TransactionViewHolder(val binding: ItemWalletTransactionSingleRowBinding) :
        RecyclerView.ViewHolder(binding.root) {

        /**
         * Binds transaction data to the UI components.
         *
         * @param transaction Token transaction response model
         */
        fun bind(transaction: TransactionItem) {
            binding.tvTransactionName.text = transaction.merchantName
            binding.tvAmount.text = transaction.formattedAmount

            binding.llStatus.visibility = if (transaction.isTransactionFailed) View.VISIBLE else View.GONE

            val type = formatTransactionType(transaction.transactionType)
            val hasType = type.isNotEmpty()
            binding.tvType.text = type
            binding.tvType.visibility = if (hasType) View.VISIBLE else View.GONE
            binding.viewTypeDivider.visibility = if (hasType) View.VISIBLE else View.GONE
            // Without a type the date starts the row, so it must line up with the merchant name.
            (binding.tvDate.layoutParams as ViewGroup.MarginLayoutParams).marginStart =
                if (hasType) binding.root.resources.getDimensionPixelSize(R.dimen.dp10) else 0
            binding.tvDate.text = transaction.formattedDate
            val time = transaction.formattedTimeStamp
            val hasTime = time.isNotEmpty()
            binding.tvTime.text = time
            binding.tvTime.visibility = if (hasTime) View.VISIBLE else View.GONE
            binding.viewDateDivider.visibility = if (hasTime) View.VISIBLE else View.GONE
        }

        /**
         * Formats the raw transaction type for display, for example "PURCHASE" becomes "Purchase".
         *
         * @param type Transaction type received from the server.
         * @return The type in sentence case, or an empty string if it is blank.
         */
        private fun formatTransactionType(type: String): String {
            return type.trim()
                .lowercase(java.util.Locale.ENGLISH)
                .replaceFirstChar { it.titlecase(java.util.Locale.ENGLISH) }
        }
    }
}
