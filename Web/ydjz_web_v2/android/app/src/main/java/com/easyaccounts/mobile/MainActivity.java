package com.easyaccounts.mobile;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(android.os.Bundle state) {
        registerPlugin(CoursePrint.class);
        super.onCreate(state);
    }
}
