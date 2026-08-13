package com.plestar.wheresapp;

import android.view.LayoutInflater;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.plestar.wheresapp.databinding.ItemContactHistoryBinding;
import java.util.List;

public class ContactActivityAdapter extends RecyclerView.Adapter<ContactActivityAdapter.ContactViewHolder> {
    private final List<NotificationGroup> contacts;
    private final OnContactClickListener listener;

    public interface OnContactClickListener {
        void onContactClick(String userId, String contactName);
    }

    public ContactActivityAdapter(List<NotificationGroup> contacts, OnContactClickListener listener) {
        this.contacts = contacts;
        this.listener = listener;
    }

    public void updateList(List<NotificationGroup> newList) {
        contacts.clear();
        contacts.addAll(newList);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ContactViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemContactHistoryBinding binding = ItemContactHistoryBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        return new ContactViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull ContactViewHolder holder, int position) {
        NotificationGroup contact = contacts.get(position);
        holder.binding.tvContactName.setText(contact.title);
        
        if (contact.unreadCount > 0) {
            holder.binding.tvUnreadCount.setVisibility(android.view.View.VISIBLE);
            holder.binding.tvUnreadCount.setText(String.valueOf(contact.unreadCount));
        } else {
            holder.binding.tvUnreadCount.setVisibility(android.view.View.GONE);
        }

        holder.binding.contactItemContainer.setOnClickListener(v -> listener.onContactClick(contact.userId, contact.title));
    }

    @Override
    public int getItemCount() {
        return contacts.size();
    }

    static class ContactViewHolder extends RecyclerView.ViewHolder {
        ItemContactHistoryBinding binding;
        ContactViewHolder(ItemContactHistoryBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}