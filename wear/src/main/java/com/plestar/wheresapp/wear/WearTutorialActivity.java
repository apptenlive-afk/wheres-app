package com.plestar.wheresapp.wear;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.RecyclerView;
import com.plestar.wheresapp.wear.databinding.ActivityWearTutorialBinding;
import com.plestar.wheresapp.wear.databinding.ItemWearTutorialBinding;

public class WearTutorialActivity extends AppCompatActivity {

    private ActivityWearTutorialBinding binding;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityWearTutorialBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        binding.pagerTutorial.setAdapter(new TutorialAdapter());
    }

    class TutorialAdapter extends RecyclerView.Adapter<TutorialAdapter.VH> {

        private final int[] icons = {
            android.R.drawable.ic_menu_share,
            android.R.drawable.ic_menu_send,
            android.R.drawable.ic_menu_mylocation
        };
        private final String[] titles = {"Your Unique ID", "Connect Mobile", "Live Tracking"};
        private final String[] descs = {
            "Share your unique WA ID with friends or family.",
            "In the Phone app, enter this ID to link your devices.",
            "They can now track your live location from their phone."
        };

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            ItemWearTutorialBinding b = ItemWearTutorialBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
            return new VH(b);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            holder.binding.ivIcon.setImageResource(icons[position]);
            holder.binding.tvTitle.setText(titles[position]);
            holder.binding.tvDesc.setText(descs[position]);

            if (position == getItemCount() - 1) {
                holder.binding.btnNext.setText("Got it!");
            } else {
                holder.binding.btnNext.setText("Next");
            }

            holder.binding.btnNext.setOnClickListener(v -> {
                if (position < getItemCount() - 1) {
                    binding.pagerTutorial.setCurrentItem(position + 1);
                } else {
                    finishTutorial();
                }
            });
        }

        @Override public int getItemCount() { return 3; }

        class VH extends RecyclerView.ViewHolder {
            ItemWearTutorialBinding binding;
            VH(ItemWearTutorialBinding b) { super(b.getRoot()); this.binding = b; }
        }
    }

    private void finishTutorial() {
        getSharedPreferences("app", MODE_PRIVATE).edit().putBoolean("tutorial_done", true).apply();
        startActivity(new Intent(this, WearHomeActivity.class));
        finish();
    }

    @Override
    public void onBackPressed() {
        if (binding.pagerTutorial.getCurrentItem() > 0) {
            binding.pagerTutorial.setCurrentItem(binding.pagerTutorial.getCurrentItem() - 1);
        } else {
            finishTutorial();
        }
    }
}
