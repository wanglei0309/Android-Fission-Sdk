// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

/**
 * Description: This class provides DiffUtil callbacks for efficiently updating the transaction list in RecyclerView.
 * The overridden methods are invoked internally by ListAdapter during list updates and are not called directly.
 **/
package com.infineon.secora.wallet.adapter

import androidx.recyclerview.widget.DiffUtil
import com.infineon.secora.wallet.models.TransactionItem

/**
 * DiffUtil callback for calculating differences between items in the
 * transaction list RecyclerView.
 *
 * Comparison strategy:
 * - Transactions are identified using a combination of
 *   transaction timestamp and transaction amount.
 * - Contents are compared using the data class equality of [TransactionItem].
 *
 * Using DiffUtil allows the RecyclerView to efficiently update only the
 * changed items instead of redrawing the entire list.
 */
class DiffCallback : DiffUtil.ItemCallback<TransactionItem>() {

    /**
     * Determines whether two items represent the same logical entity.
     *
     * This method is used to decide whether an item has been moved,
     * updated, or replaced.
     *
     * @param oldItem Item from the previous list.
     * @param newItem Item from the new list.
     * @return true if both items represent the same entity, false otherwise.
     */
    override fun areItemsTheSame(
        oldItem: TransactionItem,
        newItem: TransactionItem
    ): Boolean = oldItem.timeStamp == newItem.timeStamp && oldItem.amount == newItem.amount

    /**
     * Determines whether the contents of two items are exactly the same.
     *
     * This method is called only if [areItemsTheSame] returns true.
     * If this method returns false, the item will be re-bound to update
     * the UI with new content.
     *
     * @param oldItem Item from the previous list.
     * @param newItem Item from the new list.
     * @return true if the contents are identical, false otherwise.
     */
    override fun areContentsTheSame(
        oldItem: TransactionItem,
        newItem: TransactionItem
    ): Boolean = oldItem == newItem
}
