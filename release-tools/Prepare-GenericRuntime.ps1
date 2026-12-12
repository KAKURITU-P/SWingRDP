
param([Parameter(Mandatory)][string]$RuntimeSource)
$ErrorActionPreference='Stop'
$root=(Resolve-Path $RuntimeSource).Path
$repo=(Resolve-Path "$PSScriptRoot/..").Path
function Edit-Source($relative, [scriptblock]$edit) {
    $path=Join-Path $root $relative
    $original=[IO.File]::ReadAllText($path).Replace([string][char]13,'')
    $updated=& $edit $original
    if ($original -eq $updated) { throw "Unexpected Runtime baseline: $relative" }
    [IO.File]::WriteAllText($path,$updated)
}
$engine='core/virtualization/src/main/java/com/nextvm/core/virtualization/engine'
Copy-Item -LiteralPath "$repo/runtime-preview/SwingRdpStageOneActivity.kt" -Destination "$root/app/src/debug/java/com/nextvm/app/SwingRdpStageOneActivity.kt"
Copy-Item -LiteralPath "$repo/runtime-preview/GuestViewport.kt" -Destination "$root/$engine/GuestViewport.kt"
Edit-Source 'app/build.gradle.kts' {param($s) $s.Replace('versionCode = 1','versionCode = 2').Replace('versionName = "1.0.0-alpha01"','versionName = "0.1.3-preview"')}
Edit-Source 'app/src/debug/AndroidManifest.xml' {param($s)
    $services = foreach ($slot in 2..7) {
        '        <service android:name="com.nextvm.core.virtualization.engine.RemoteGuestSurfaceServiceSlot'+$slot+
        '" android:process=":p'+$slot+'" android:exported="true" android:permission="dev.swingrdp.permission.EMBED_INPUT" />'
    }
    $s.Replace('        <activity',($services -join [char]10)+[char]10+'        <activity')
}
Edit-Source 'app/src/main/AndroidManifest.xml' {param($s)
    [regex]::Replace($s,'(?m)^    <uses-permission android:name="android.permission.(?:READ_EXTERNAL_STORAGE|WRITE_EXTERNAL_STORAGE|MANAGE_EXTERNAL_STORAGE|QUERY_ALL_PACKAGES|REQUEST_INSTALL_PACKAGES)"(?:[^\n>]*\n\s*tools:ignore="[^"]+")? */>\n','')
}
Edit-Source "$engine/VirtualEngine.kt" {param($s)
    $s.Replace('remoteGuest: Boolean = false): VmResult<Unit>','remoteGuest: Boolean = false, guestViewport: IntArray? = null): VmResult<Unit>').Replace('if (remoteGuest) putExtra(RemoteGuestContent.EXTRA, true)',@'
                if (remoteGuest) {
                    putExtra(RemoteGuestContent.EXTRA, true)
                    putExtra(RemoteGuestContent.PACKAGE, app.packageName)
                    putExtra(GuestViewport.EXTRA, guestViewport)
                }
'@.Trim())
}
Edit-Source "$engine/ActivityThreadHook.kt" {param($s)
    $s.Replace('                    resMgr.injectResourcesIntoContext(activity, guestResources!!)',@'
                    GuestViewport.apply(guestResources!!, activity.intent?.getIntArrayExtra(GuestViewport.EXTRA))
                    resMgr.injectResourcesIntoContext(activity, guestResources!!)
'@.TrimEnd())
}
Edit-Source "$engine/RemoteGuestSurfaceService.kt" {param($s)
    $s=$s.Replace("activity.javaClass.name.substringBeforeLast('.')", 'activity.intent.getStringExtra(RemoteGuestContent.PACKAGE)')
    $s=$s.Replace('width !in 27..4096 || height !in 31..4096 || width * 31 != height * 27 ||','width !in 1..8192 || height !in 1..8192 ||')
    $s=$s.Replace('            val root = ObservedContent(article.activity)',@'
            GuestViewport.apply(article.activity.resources, intArrayOf(width, height, data.getInt("density")))
            val root = ObservedContent(article.activity).apply {
                setOnApplyWindowInsetsListener { _, _ -> android.view.WindowInsets.CONSUMED }
            }
'@.TrimEnd())
    $s=$s.Replace('    const val EXTRA = "dev.swingrdp.phase4.REMOTE_GUEST"','    const val EXTRA = "dev.swingrdp.phase4.REMOTE_GUEST"'+[char]10+'    const val PACKAGE = "dev.swingrdp.input.GUEST_PACKAGE"')
    $s=[regex]::Replace($s,'(?s)    private val approvedActivities = setOf\(.*?\)\n','')
    $s=$s.Replace('if (activity.javaClass.name !in approvedActivities ||','if (activity.intent.getStringExtra(PACKAGE).isNullOrEmpty() ||')
    $slots = (2..7 | ForEach-Object { "class RemoteGuestSurfaceServiceSlot$_ : RemoteGuestSurfaceService()" }) -join [char]10
    $s.Replace('internal object RemoteGuestContent', $slots+[char]10+[char]10+'internal object RemoteGuestContent')
}

Edit-Source "$engine/ActivityThreadHook.kt" {param($s)
    $s.Replace('                    GuestViewport.apply(guestResources!!, activity.intent?.getIntArrayExtra(GuestViewport.EXTRA))', @'
                    RemoteGuestContent.inherit(activity, packageName)
                    GuestViewport.apply(guestResources!!, activity.intent?.getIntArrayExtra(GuestViewport.EXTRA))
'@.TrimEnd())
}
Edit-Source "$engine/RemoteGuestSurfaceService.kt" {param($s)
    $s=$s.Replace('    private var container: FrameLayout? = null','    private var container: FrameLayout? = null'+[char]10+'    private var onGuestChanged: ((RemoteGuestContent.Article) -> Unit)? = null')
    $s=$s.Replace('            root.addView(article.view, FrameLayout.LayoutParams(-1, -1))', @'
            fun attach(guest: RemoteGuestContent.Article) {
                GuestViewport.apply(guest.activity.resources, intArrayOf(width, height, data.getInt("density")))
                root.removeAllViews()
                root.addView(guest.view, FrameLayout.LayoutParams(-1, -1))
            }
            attach(article)
            val listener: (RemoteGuestContent.Article) -> Unit = { changed ->
                if (changed.activity.intent.getStringExtra(RemoteGuestContent.PACKAGE) == data.getString("guest")) attach(changed)
            }
            onGuestChanged = listener
            RemoteGuestContent.listener = listener
'@.TrimEnd())
    $s=$s.Replace('        client = null'+[char]10+'        viewHost?.release()', @'
        client = null
        if (RemoteGuestContent.listener === onGuestChanged) RemoteGuestContent.listener = null
        onGuestChanged = null
        viewHost?.release()
'@.TrimEnd())
    $s=$s.Replace('    private var currentArticle: Article? = null', @'
    private var currentArticle: Article? = null
    var listener: ((Article) -> Unit)? = null

    fun inherit(activity: Activity, guestPackage: String) {
        val previous = current()?.activity?.intent ?: return
        val next = activity.intent ?: return
        if (next.hasExtra(EXTRA) || guestPackage != previous.getStringExtra(PACKAGE)) return
        next.putExtra(EXTRA, true)
        next.putExtra(PACKAGE, guestPackage)
        next.putExtra(GuestViewport.EXTRA, previous.getIntArrayExtra(GuestViewport.EXTRA))
    }
'@.TrimEnd())
    $s.Replace('        currentArticle = Article(activity, view)', @'
        val article = Article(activity, view)
        currentArticle = article
        listener?.invoke(article)
'@.TrimEnd())
}
