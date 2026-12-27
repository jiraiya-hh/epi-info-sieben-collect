package org.odk.collect.android.configure.qr

import org.odk.collect.qrcode.BarcodeScannerViewContainer
import org.odk.collect.qrcode.zxing.ZxingBarcodeScannerViewFactory
import org.odk.collect.shared.settings.Settings

/** Always ZXing: Google's scanner sends how it is used to Google. */
@Suppress("UNUSED_PARAMETER")
class SettingsBarcodeScannerViewFactory(settings: Settings) :
    BarcodeScannerViewContainer.Factory by ZxingBarcodeScannerViewFactory()
