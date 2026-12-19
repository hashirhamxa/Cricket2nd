package livecricket.livecrickettv.cricketstreaming.activities

import android.os.Bundle
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import livecricket.livecrickettv.cricketstreaming.R
import livecricket.livecrickettv.cricketstreaming.adapters.ScoreLineAdapter
import livecricket.livecrickettv.cricketstreaming.ads.AdsHelper
import livecricket.livecrickettv.cricketstreaming.database.MatchEntity
import livecricket.livecrickettv.cricketstreaming.models.Inning
import livecricket.livecrickettv.cricketstreaming.network.AppRepository
import livecricket.livecrickettv.cricketstreaming.viewmodels.ScoreDetailViewModel
import javax.inject.Inject

@AndroidEntryPoint
class ScoreDetailActivity : AppCompatActivity() {

    @Inject
    lateinit var repository: AppRepository

    private val viewModel: ScoreDetailViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        getWindow().setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        setContentView(R.layout.activity_match_detail)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.scrollView)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(bottom = systemBars.bottom)
            insets
        }
        val matchId = intent.getStringExtra("MATCH_ID") ?: ""

        findViewById<android.widget.ImageButton>(R.id.btn_back).setOnClickListener {
            if (isFinishing || isDestroyed) return@setOnClickListener
            AdsHelper.getInstance(applicationContext)
                .showAd_Mob_X_Inter_With_Time(this@ScoreDetailActivity) {
                    if (!isFinishing && !isDestroyed) {
                        finish()
                    }
                }
        }

        val rvScores = findViewById<RecyclerView>(R.id.recycler_scores)
        rvScores.layoutManager = LinearLayoutManager(this)

        lifecycleScope.launch {
            viewModel.match.collect { match ->
                match?.let { bindMatchData(it, rvScores) }
            }
        }

        if (matchId.isNotEmpty()) {
            viewModel.loadMatch(matchId)
        }
        loadAds()
    }

    private fun loadAds() {
        lifecycleScope.launch {
            val ads = repository.getAllAds()

            // Preload ads
            AdsHelper.getInstance(this@ScoreDetailActivity)
                .preloadAdsByPlatform()
        }
    }

    override fun onBackPressed() {
        if (isFinishing || isDestroyed) return
        AdsHelper.getInstance(applicationContext)
            .showAd_Mob_X_Inter_With_Time(this@ScoreDetailActivity) {
                if (!isFinishing && !isDestroyed) {
                    super.onBackPressed()
                }
            }
    }

    private fun bindMatchData(match: MatchEntity, rv: RecyclerView) {
        findViewById<TextView>(R.id.text_match_name).text = "${match.team1} vs ${match.team2}"
        findViewById<TextView>(R.id.text_match_status).text = match.status

        findViewById<TextView>(R.id.text_venue).text = "Venue: ${match.venue}"
        findViewById<TextView>(R.id.text_date).text = "Date: ${match.date}"
        findViewById<TextView>(R.id.text_match_type).text = "Type: ${match.matchType}"

        if (!match.scoreJson.isNullOrEmpty()) {
            val type = object : TypeToken<List<Inning>>() {}.type
            val scores: List<Inning> = Gson().fromJson(match.scoreJson, type)
            rv.adapter = ScoreLineAdapter(scores)
        }
    }
}
