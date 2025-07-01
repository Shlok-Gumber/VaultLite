package com.shlok.vaultlite;

import android.content.Context;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.appcompat.widget.PopupMenu;
import java.util.ArrayList;

public class FileListAdapter extends ArrayAdapter<String> {

    private final Context context;
    private final ArrayList<String> fileNames;
    private final FileActionListener listener;

    public interface FileActionListener {
        void onDecryptClick(String fileName);
        void onDeleteClick(String fileName);  // 👈 Add this
        void onModifyClick(String fileName);
        void onShareClick(String fileName);
        void onViewClick(String fileName);
        void onRenameClick(String fileName);
    }

    public FileListAdapter(Context context, ArrayList<String> fileNames, FileActionListener listener) {
        super(context, 0, fileNames);
        this.context = context;
        this.fileNames = fileNames;
        this.listener = listener;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        String fileName = getItem(position);

        if (convertView == null) {
            convertView = LayoutInflater.from(context).inflate(R.layout.file_item, parent, false);
        }

        TextView textFileName = convertView.findViewById(R.id.text_file_name);
        ImageButton buttonMenu = convertView.findViewById(R.id.button_menu);

        textFileName.setText(fileName);

        buttonMenu.setOnClickListener(v -> {
            PopupMenu popup = new PopupMenu(context, buttonMenu);
            popup.inflate(R.menu.file_menu);
            popup.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == R.id.action_decrypt) {
                    listener.onDecryptClick(fileName);
                    return true;
                } else if (item.getItemId() == R.id.action_delete) {
                    listener.onDeleteClick(fileName);
                    return true;
                } else if (item.getItemId() == R.id.action_modify_decrypt) {
                    listener.onModifyClick(fileName);
                    return true;
                }
                else if (item.getItemId() == R.id.action_view) {
                    listener.onViewClick(fileName);
                    return true;
                }
                else if (item.getItemId() == R.id.action_share) {
                    listener.onShareClick(fileName);
                    return true;
                }
                else if (item.getItemId() == R.id.action_rename) {
                    listener.onRenameClick(fileName);
                    return true;
                }
                return false;
            });
            popup.show();
        });

        return convertView;
    }
}
