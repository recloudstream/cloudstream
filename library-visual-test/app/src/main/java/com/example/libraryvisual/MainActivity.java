package com.example.libraryvisual;

import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.HorizontalScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

public class MainActivity extends AppCompatActivity {
    private final String[] tabs = {"Watching", "Plan to Watch", "Completed", "Favorites"};
    private final String[] sorts = {"Alphabetical (A to Z)", "Alphabetical (Z to A)", "Updated (New to Old)", "Updated (Old to New)", "Release Date (New to Old)", "Release Date (Old to New)"};
    private int sortIndex = 0;
    private int bg, panel, fg, muted, outline, accent;
    private TextView pageTitle;
    private int dp(float n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private GradientDrawable shape(int color, float radius, int stroke) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius));
        if (stroke != 0) d.setStroke(dp(1), stroke); return d;
    }
    private TextView text(String s, float size, int color, boolean bold) {
        TextView v = new TextView(this); v.setText(s); v.setTextSize(size); v.setTextColor(color);
        if (bold) v.setTypeface(v.getTypeface(), Typeface.BOLD); return v;
    }
    private LinearLayout column() { LinearLayout v = new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL); return v; }
    private LinearLayout row() { LinearLayout v = new LinearLayout(this); v.setOrientation(LinearLayout.HORIZONTAL); v.setGravity(Gravity.CENTER_VERTICAL); return v; }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        bg=getColor(R.color.background); panel=getColor(R.color.panel); fg=getColor(R.color.foreground); muted=getColor(R.color.muted); outline=getColor(R.color.outline); accent=getColor(R.color.accent);
        boolean light=(getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)!=Configuration.UI_MODE_NIGHT_YES;
        getWindow().getDecorView().setSystemUiVisibility(light ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0);
        LinearLayout root=column(); root.setBackgroundColor(bg); root.setFocusableInTouchMode(true); setContentView(root);
        LinearLayout search=row(); search.setBackground(shape(panel, 100, outline));
        TextView icon=text("⌕", 29, fg, false); icon.setGravity(Gravity.CENTER); search.addView(icon,new LinearLayout.LayoutParams(dp(48),dp(54)));
        EditText input=new EditText(this); input.setSingleLine(true); input.setTextSize(16); input.setTextColor(fg); input.setHintTextColor(muted); input.setHint("Search"); input.setBackgroundColor(Color.TRANSPARENT); input.setInputType(InputType.TYPE_CLASS_TEXT); search.addView(input,new LinearLayout.LayoutParams(0,dp(54),1));
        LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,dp(56)); sp.setMargins(dp(24),dp(12),dp(24),dp(4)); root.addView(search,sp);
        input.setOnFocusChangeListener((v,focused)-> { LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)search.getLayoutParams(); p.leftMargin=p.rightMargin=dp(focused?12:24); search.setLayoutParams(p); });
        LinearLayout heading=row(); TextView headingTitle=text("Your library",22,fg,true); heading.addView(headingTitle,new LinearLayout.LayoutParams(0,-2,1)); heading.addView(text("All your saved titles",12,muted,false));
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2); hp.setMargins(dp(18),dp(19),dp(18),dp(6)); root.addView(heading,hp);
        HorizontalScrollView chipScroll=(HorizontalScrollView)getLayoutInflater().inflate(R.layout.library_filter_chips, root, false);
        ChipGroup chipGroup=chipScroll.findViewById(R.id.library_chip_group);
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-1,-2); tp.setMargins(dp(4),dp(6),dp(4),0); root.addView(chipScroll,tp);
        LinearLayout card=column(); card.setBackground(shape(panel,30,outline)); card.setPadding(0,dp(15),0,0);
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,0,1); cp.setMargins(dp(12),dp(4),dp(12),dp(8)); root.addView(card,cp);
        LinearLayout cardHeader=row(); cardHeader.setPadding(dp(15),0,dp(15),0); pageTitle=text(tabs[0],19,fg,true); cardHeader.addView(pageTitle,new LinearLayout.LayoutParams(0,-2,1)); cardHeader.addView(text("0 titles",12,muted,false));
        TextView sort=text("☰  Sort",14,fg,false); sort.setGravity(Gravity.CENTER); sort.setBackground(shape(bg,24,outline)); LinearLayout.LayoutParams sop=new LinearLayout.LayoutParams(dp(84),dp(40)); sop.leftMargin=dp(10); cardHeader.addView(sort,sop); sort.setOnClickListener(v->showSort()); card.addView(cardHeader);
        ViewPager2 pager=new ViewPager2(this); pager.setAdapter(new PageAdapter()); LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(-1,0,1); pp.topMargin=dp(14); card.addView(pager,pp);
        // Match the production LibraryScrollTransformer: content padding follows page position.
        pager.setPageTransformer((page, position)-> { int p=Math.round(-position*page.getWidth()); View content=((ViewGroup)page).getChildAt(0); content.setPadding(p,0,-p,0); });
        // Use the Home filter chip style and phone shape, without TabLayout's
        // equal-width containers. Selection stays in sync in both directions.
        for (int i=0; i<tabs.length; i++) {
            Chip chip=(Chip)getLayoutInflater().inflate(R.layout.library_filter_chip, chipGroup, false);
            chip.setId(View.generateViewId()); chip.setText(tabs[i]);
            chip.setShapeAppearanceModel(chip.getShapeAppearanceModel().toBuilder().setAllCornerSizes(dp(30)).build());
            chip.setChipStrokeColor(androidx.appcompat.content.res.AppCompatResources.getColorStateList(this, R.color.phone_chip_outline));
            chip.setChipStrokeWidth(dp(1)); chipGroup.addView(chip);
            final int index=i;
            chip.setOnClickListener(v -> { if (pager.getCurrentItem()!=index) pager.setCurrentItem(index, true); });
        }
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback(){
            @Override public void onPageSelected(int position){
                Chip selected=(Chip)chipGroup.getChildAt(position);
                if (!selected.isChecked()) chipGroup.check(selected.getId());
                pageTitle.setText(tabs[position]);
                selected.post(() -> chipScroll.smoothScrollTo(Math.max(0, selected.getLeft() - (chipScroll.getWidth()-selected.getWidth())/2),0));
            }
        });
        int initial=Math.min(pager.getCurrentItem(), tabs.length-1);
        chipGroup.check(chipGroup.getChildAt(initial).getId()); pageTitle.setText(tabs[initial]);
        LinearLayout nav=row(); nav.setGravity(Gravity.CENTER); nav.setBackground(shape(getColor(R.color.nav),28,outline));
        String[] names={"⌂\nHome","⌕\nSearch","▣\nLibrary","⚙\nSettings"};
        for(int i=0;i<names.length;i++){ TextView n=text(names[i],12,i==2?accent:muted,i==2); n.setGravity(Gravity.CENTER); nav.addView(n,new LinearLayout.LayoutParams(0,dp(58),1)); }
        LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,dp(58)); np.setMargins(dp(12),0,dp(12),dp(8)); root.addView(nav,np);
    }
    private void showSort(){
        BottomSheetDialog dialog=new BottomSheetDialog(this); LinearLayout body=column(); body.setPadding(dp(20),dp(18),dp(20),dp(20)); body.setBackground(shape(panel,28,0)); TextView title=text("Sort by",20,fg,true); title.setPadding(dp(4),0,0,dp(12)); body.addView(title);
        for(int i=0;i<sorts.length;i++){ final int index=i; LinearLayout row=row(); row.setPadding(dp(12),0,dp(12),0); TextView label=text(sorts[i],16,fg,false); row.addView(label,new LinearLayout.LayoutParams(0,dp(52),1)); label.setGravity(Gravity.CENTER_VERTICAL); TextView check=text(i==sortIndex?"✓":"",22,fg,false); row.addView(check); row.setOnClickListener(v->{sortIndex=index; dialog.dismiss();}); body.addView(row); }
        dialog.setContentView(body); dialog.show();
    }
    private class PageAdapter extends RecyclerView.Adapter<PageAdapter.Holder>{
        class Holder extends RecyclerView.ViewHolder { Holder(FrameLayout v){super(v);} }
        @Override public Holder onCreateViewHolder(ViewGroup parent,int type){ FrameLayout outer=new FrameLayout(MainActivity.this); outer.setLayoutParams(new RecyclerView.LayoutParams(-1,-1)); FrameLayout content=new FrameLayout(MainActivity.this); outer.addView(content,new FrameLayout.LayoutParams(-1,-1)); TextView empty=text("Your library is empty :(",14,muted,false); empty.setGravity(Gravity.CENTER); FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER); lp.setMargins(dp(30),dp(30),dp(30),dp(30)); content.addView(empty,lp); return new Holder(outer); }
        @Override public void onBindViewHolder(Holder holder,int position){} @Override public int getItemCount(){return tabs.length;}
    }
}
