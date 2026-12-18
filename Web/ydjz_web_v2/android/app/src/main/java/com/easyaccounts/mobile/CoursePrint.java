package com.easyaccounts.mobile;

import android.content.Context;
import android.print.PrintAttributes;
import android.print.PrintManager;
import android.text.TextUtils;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

@CapacitorPlugin(name = "CoursePrint")
public class CoursePrint extends Plugin {
    private WebView document;
    @PluginMethod
    public void print(PluginCall call) {
        String text = call.getString("text", "");
        if (text.isEmpty() || text.length() > 60000) {
            call.reject("Invalid report");
            return;
        }
        getActivity().runOnUiThread(() -> {
            try {
                document = new WebView(getActivity());
                document.setWebViewClient(new WebViewClient() {
                    @Override public void onPageFinished(WebView page, String url) {
                        try {
                            PrintManager manager = (PrintManager)getActivity().getSystemService(Context.PRINT_SERVICE);
                            manager.print("EasyAccounts", page.createPrintDocumentAdapter("EasyAccounts"), new PrintAttributes.Builder().build());
                            call.resolve();
                        } catch (RuntimeException e) { call.reject("Printing unavailable", e); }
                    }
                });
                document.loadDataWithBaseURL(null, "<meta charset=utf-8><div style='font:16px/1.8 sans-serif;white-space:pre-wrap;overflow-wrap:anywhere'>" +
                        TextUtils.htmlEncode(text) + "</div>", "text/html", "UTF-8", null);
            } catch (RuntimeException e) { call.reject("Printing unavailable", e); }
        });
    }
}
