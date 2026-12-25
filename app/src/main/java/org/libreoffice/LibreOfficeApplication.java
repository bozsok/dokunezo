/*
 *
 *  * This file is part of the LibreOffice project.
 *  *
 *  * This Source Code Form is subject to the terms of the Mozilla Public
 *  * License, v. 2.0. If a copy of the MPL was not distributed with this
 *  * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 *
 */

package org.libreoffice;

import android.app.Application;
import android.os.Handler;

import hu.sajat.docviewer.data.CacheFileBridge;
import hu.sajat.docviewer.data.ThemePreferences;

public class LibreOfficeApplication extends Application {

    private static Handler mainHandler;

    public LibreOfficeApplication() {
        mainHandler = new Handler();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        ThemePreferences.applySavedTheme(this);
        CacheFileBridge.clearStaleCache(this);
    }

    public static Handler getMainHandler() {
        return mainHandler;
    }
}
