package com.novafx.player.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.novafx.player.R
import com.novafx.player.data.PlayerPrefs
import com.novafx.player.data.VideoScanner
import com.novafx.player.model.VideoFolder
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: PlayerPrefs
    private lateinit var folderAdapter: FolderAdapter
    private lateinit var videoAdapter: VideoAdapter
    private lateinit var recyclerView: RecyclerView
    private lateinit var btnBack: ImageButton
    private lateinit var btnRefresh: ImageButton
    private lateinit var btnOpenFile: MaterialButton
    private lateinit var btnPermission: MaterialButton
    private lateinit var tvSubtitle: TextView
    private lateinit var tvEmpty: TextView
    private lateinit var progressBar: ProgressBar

    private val scanExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentFolder: VideoFolder? = null
    private var allFolders: List<VideoFolder> = emptyList()

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            btnPermission.visibility = View.GONE
            loadFolders()
        } else {
            btnPermission.visibility = View.VISIBLE
            tvEmpty.text = getString(R.string.permission_hint)
            tvEmpty.visibility = View.VISIBLE
        }
    }

    private val openFileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            launchPlayer(uri, null)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = PlayerPrefs(this)
        recyclerView = findViewById(R.id.recyclerView)
        btnBack = findViewById(R.id.btnBack)
        btnRefresh = findViewById(R.id.btnRefresh)
        btnOpenFile = findViewById(R.id.btnOpenFile)
        btnPermission = findViewById(R.id.btnPermission)
        tvSubtitle = findViewById(R.id.tvSubtitle)
        tvEmpty = findViewById(R.id.tvEmpty)
        progressBar = findViewById(R.id.progressBar)

        folderAdapter = FolderAdapter { folder -> showVideosInFolder(folder) }
        videoAdapter = VideoAdapter(prefs) { video -> launchPlayer(video.uri, video.title) }

        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = folderAdapter

        btnBack.setOnClickListener { showFoldersView() }
        btnRefresh.setOnClickListener { checkPermissionAndScan() }
        btnOpenFile.setOnClickListener { openFileLauncher.launch(arrayOf("video/*")) }
        btnPermission.setOnClickListener { requestVideoPermission() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentFolder != null) {
                    showFoldersView()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        checkPermissionAndScan()
    }

    override fun onResume() {
        super.onResume()
        if (currentFolder != null) {
            videoAdapter.notifyDataSetChanged()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scanExecutor.shutdownNow()
        videoAdapter.shutdown()
    }

    private fun requiredPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    private fun hasVideoPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, requiredPermission()) == PackageManager.PERMISSION_GRANTED

    private fun checkPermissionAndScan() {
        if (hasVideoPermission()) {
            btnPermission.visibility = View.GONE
            loadFolders()
        } else {
            btnPermission.visibility = View.VISIBLE
            tvEmpty.text = getString(R.string.permission_hint)
            tvEmpty.visibility = View.VISIBLE
            requestVideoPermission()
        }
    }

    private fun requestVideoPermission() {
        permLauncher.launch(requiredPermission())
    }

    private fun loadFolders() {
        progressBar.visibility = View.VISIBLE
        tvEmpty.visibility = View.GONE
        val appCtx = applicationContext
        scanExecutor.execute {
            val result = VideoScanner.scanFolders(appCtx)
            mainHandler.post {
                progressBar.visibility = View.GONE
                allFolders = result
                val cur = currentFolder
                if (cur != null) {
                    val refreshed = result.firstOrNull { it.name == cur.name }
                    if (refreshed != null) {
                        showVideosInFolder(refreshed)
                    } else {
                        showFoldersView()
                    }
                } else {
                    showFoldersView()
                }
            }
        }
    }

    private fun showFoldersView() {
        currentFolder = null
        btnBack.visibility = View.GONE
        tvSubtitle.text = "${getString(R.string.folders_title)} (${allFolders.size})"
        recyclerView.adapter = folderAdapter
        folderAdapter.submit(allFolders)
        tvEmpty.text = getString(R.string.empty_videos)
        tvEmpty.visibility = if (allFolders.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun showVideosInFolder(folder: VideoFolder) {
        currentFolder = folder
        btnBack.visibility = View.VISIBLE
        tvSubtitle.text = "${folder.name} • ${folder.videos.size} видео"
        recyclerView.adapter = videoAdapter
        videoAdapter.submit(folder.videos)
        tvEmpty.visibility = if (folder.videos.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun launchPlayer(uri: Uri, title: String?) {
        val intent = Intent(this, PlayerActivity::class.java).apply {
            data = uri
            if (!title.isNullOrBlank()) putExtra(PlayerActivity.EXTRA_TITLE, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(intent)
    }
}
