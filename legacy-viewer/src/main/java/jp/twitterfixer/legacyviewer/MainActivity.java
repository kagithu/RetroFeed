package jp.twitterfixer.legacyviewer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.AsyncTask;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.json.JSONArray;
import org.json.JSONObject;

public final class MainActivity extends Activity {
    private static final String PREFS = "retrofeed";
    private static final String SOURCES_KEY = "source_accounts";
    private static final String LEGACY_ACCOUNTS_KEY = "public_accounts";
    private static final String FOLLOWING_PREFIX = "following_";
    private static final String SYNC_INTERVAL_KEY = "sync_interval_minutes";
    private static final String MONITORS_KEY = "monitored_accounts";
    private static final String MONITOR_INTERVAL_KEY = "monitor_interval_minutes";
    private static final String CACHE_INTERVAL_KEY = "api_cache_minutes";
    private static final String POSTS_PER_FOLLOWEE_KEY = "posts_per_followee";
    private static final String HOME_CACHE_KEY = "home_posts_cache_v1";
    private static final String BOOKMARK_PREFIX = "bookmark_post_";
    private static final int MAX_ACCOUNTS = 8;
    private static final int MAX_FOLLOWING_PER_REFRESH = 100;
    private static final int MAX_PARALLEL_REQUESTS = 4;
    private static final int API_USAGE_BAR_SCALE = 100;
    private static final int MAX_MONITORED_ACCOUNTS = 10;
    private static final int MAX_VISIBLE_POSTS = 40;
    private static final int INK = Color.rgb(45, 50, 54);
    private static final int PAPER = Color.rgb(246, 239, 222);
    private static final int BLUE = Color.rgb(48, 105, 139);
    private static final String TAB_HOME = "home";
    private static final String TAB_CONNECTIONS = "connections";
    private static final String TAB_SEARCH = "search";
    private static final String TAB_ACCOUNT = "account";
    private static final String TAB_PROFILE = "profile";
    private static final String TAB_SETTINGS = "settings";
    private static final String SEARCH_USERS = "users";
    private static final String SEARCH_POSTS = "posts";
    private static final ExecutorService TIMELINE_EXECUTOR =
            Executors.newFixedThreadPool(MAX_PARALLEL_REQUESTS);

    private LinearLayout appRoot;
    private LinearLayout screen;
    private LinearLayout bottomTabs;
    private LinearLayout headerBar;
    private TextView appTitle;
    private TextView appSubtitle;
    private TextView notice;
    private ProgressBar progress;
    private EditText searchInput;
    private EditText profileInput;
    private EditText wizardInput;
    private LinearLayout followSelectionList;
    private final List<CheckBox> followChecks = new ArrayList<CheckBox>();

    private String activeTab = TAB_HOME;
    private String transientScreen = "";
    private String imageReturnScreen = "";
    private String searchMode = SEARCH_USERS;
    private String discoverCategory = "all";
    private String discoverTag = "";
    private String profileCategory = "all";
    private Map<String, Integer> currentTopicCounts =
            new HashMap<String, Integer>();
    private String searchQuery = "";
    private String wizardOwner = "";
    private String wizardReturnTab = TAB_HOME;
    private boolean setupWizard;
    private boolean popularSort;
    private boolean resumed;
    private FxTwitterApi.Profile currentProfile;
    private FxTwitterApi.Post currentDetail;
    private List<FxTwitterApi.Profile> selectionProfiles =
            new ArrayList<FxTwitterApi.Profile>();
    private List<FxTwitterApi.Post> homePosts = new ArrayList<FxTwitterApi.Post>();
    private List<FxTwitterApi.Post> currentReplies = new ArrayList<FxTwitterApi.Post>();
    private String replyCursor = "";
    private List<FxTwitterApi.Post> profilePosts = new ArrayList<FxTwitterApi.Post>();
    private List<FxTwitterApi.Post> searchPostResults =
            new ArrayList<FxTwitterApi.Post>();
    private List<FxTwitterApi.Profile> searchUserResults =
            new ArrayList<FxTwitterApi.Profile>();
    private List<String> localUserMatches = new ArrayList<String>();
    private LoadTask activeTask;

    private FxTwitterApi api;
    private final ImageLoader imageLoader = new ImageLoader();
    private final Handler handler = new Handler();
    private final Runnable clearNotice = new Runnable() {
        public void run() {
            notice.setVisibility(View.GONE);
            notice.setText("");
        }
    };
    private final Runnable autoSync = new Runnable() {
        public void run() {
            int minutes = getSyncInterval();
            if (resumed && minutes > 0) {
                if (activeTask == null && !setupWizard && getSourceAccounts().size() > 0) {
                    loadHome(true);
                }
                scheduleAutoSync();
            }
        }
    };

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        api = new FxTwitterApi(this);
        buildScreen();
        homePosts = loadCachedHomePosts();
        List<String> sources = getSourceAccounts();
        if (sources.size() == 0) {
            startWizard(TAB_HOME, "");
        } else if (!hasFollowingSelection(sources.get(0))) {
            startWizard(TAB_HOME, sources.get(0));
        } else {
            showTab(TAB_HOME);
            loadHome(false);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        scheduleAutoSync();
    }

    @Override
    protected void onPause() {
        resumed = false;
        handler.removeCallbacks(autoSync);
        ApiUsage.flush(this);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(autoSync);
        handler.removeCallbacks(clearNotice);
        if (activeTask != null) {
            activeTask.cancel(true);
        }
        ApiUsage.flush(this);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if ("image".equals(transientScreen)) {
            if ("detail".equals(imageReturnScreen) && currentDetail != null) {
                renderDetail(currentDetail);
            } else {
                transientScreen = "";
                showTab(activeTab);
            }
        } else if ("detail".equals(transientScreen)) {
            transientScreen = "";
            showTab(activeTab);
        } else if ("settings".equals(transientScreen)) {
            showTab(TAB_ACCOUNT);
        } else if (setupWizard && getSourceAccounts().size() > 0) {
            showTab(wizardReturnTab);
        } else {
            super.onBackPressed();
        }
    }

    private void buildScreen() {
        appRoot = new LinearLayout(this);
        appRoot.setOrientation(LinearLayout.VERTICAL);
        appRoot.setBackgroundColor(Color.rgb(230, 230, 230));

        headerBar = new LinearLayout(this);
        headerBar.setOrientation(LinearLayout.HORIZONTAL);
        headerBar.setGravity(Gravity.CENTER_VERTICAL);
        headerBar.setPadding(dp(12), dp(8), dp(12), dp(7));
        headerBar.setBackgroundDrawable(gradient(
                new int[] {Color.rgb(94, 151, 181), Color.rgb(35, 91, 126)},
                Color.rgb(29, 75, 103), dp(4)));
        appTitle = new TextView(this);
        appTitle.setText("RetroFeed");
        appTitle.setTextColor(Color.WHITE);
        appTitle.setTextSize(21);
        appTitle.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout titleBlock = new LinearLayout(this);
        titleBlock.setOrientation(LinearLayout.VERTICAL);
        titleBlock.addView(appTitle, matchWrap());
        appSubtitle = new TextView(this);
        appSubtitle.setText("PUBLIC POSTS  /  READ ONLY");
        appSubtitle.setTextColor(Color.rgb(221, 235, 239));
        appSubtitle.setTextSize(10);
        titleBlock.addView(appSubtitle, matchWrap());
        headerBar.addView(titleBlock, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        TextView searchAction = new TextView(this);
        searchAction.setText(LegacyText.localize("検索"));
        searchAction.setTextColor(Color.WHITE);
        searchAction.setTextSize(14);
        searchAction.setGravity(Gravity.CENTER);
        searchAction.setPadding(dp(6), 0, dp(6), 0);
        searchAction.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                showTab(TAB_SEARCH);
            }
        });
        headerBar.addView(searchAction, new LinearLayout.LayoutParams(dp(52), dp(44)));
        appRoot.addView(headerBar, matchWrap());

        notice = new TextView(this);
        notice.setTextColor(INK);
        notice.setTextSize(12);
        notice.setPadding(dp(10), dp(5), dp(10), dp(5));
        notice.setVisibility(View.GONE);
        appRoot.addView(notice, matchWrap());
        progress = new ProgressBar(this);
        progress.setIndeterminate(true);
        progress.setVisibility(View.GONE);
        appRoot.addView(progress, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(24)));

        screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setPadding(dp(7), dp(5), dp(7), dp(4));
        appRoot.addView(screen, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));

        bottomTabs = new LinearLayout(this);
        bottomTabs.setOrientation(LinearLayout.HORIZONTAL);
        bottomTabs.setPadding(0, 0, 0, 0);
        bottomTabs.setBackgroundColor(Color.rgb(33, 38, 44));
        addTabButton(TAB_HOME, "H", LegacyText.localize("ホーム"));
        addTabButton(TAB_CONNECTIONS, "@", LegacyText.localize("つながり"));
        addTabButton(TAB_SEARCH, "#", LegacyText.localize("見つける"));
        addTabButton(TAB_ACCOUNT, "A", LegacyText.localize("アカウント"));
        appRoot.addView(bottomTabs, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(54)));
        setContentView(appRoot);
    }

    private void addTabButton(final String tab, String icon, String label) {
        final Button tabButton = new Button(this);
        tabButton.setText(icon + "\n" + label);
        tabButton.setGravity(Gravity.CENTER);
        tabButton.setTag(tab);
        tabButton.setTextSize(12);
        tabButton.setPadding(dp(1), dp(2), dp(1), dp(2));
        tabButton.setBackgroundColor(Color.rgb(42, 47, 53));
        tabButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                showTab(tab);
            }
        });
        bottomTabs.addView(tabButton, new LinearLayout.LayoutParams(
                0, dp(54), 1.0f));
    }

    private void showTab(String tab) {
        boolean homeRefreshRunning = activeTask != null
                && "home".equals(activeTask.mode);
        if (activeTask != null && !homeRefreshRunning) {
            activeTask.cancel(true);
            activeTask = null;
        }
        progress.setVisibility(View.GONE);
        clearNoticeNow();
        setupWizard = false;
        transientScreen = "";
        activeTab = tab;
        bottomTabs.setVisibility(View.VISIBLE);
        headerBar.setVisibility(View.VISIBLE);
        updateHeaderTitle();
        updateTabColors();
        if (TAB_HOME.equals(tab)) {
            renderHome();
        } else if (TAB_CONNECTIONS.equals(tab)) {
            renderConnections();
        } else if (TAB_SEARCH.equals(tab)) {
            renderSearch();
        } else if (TAB_ACCOUNT.equals(tab)) {
            renderAccount();
        } else {
            renderSettings();
        }
        if (TAB_HOME.equals(tab) && homeRefreshRunning) {
            showLoading(homePosts.size() > 0
                    ? "保存済みフィードを表示中・最新投稿を更新中…"
                    : "ホームフィードを更新中…");
        }
    }

    private void updateHeaderTitle() {
        if (TAB_HOME.equals(activeTab)) {
            appTitle.setText(LegacyText.localize("ホーム"));
        } else if (TAB_CONNECTIONS.equals(activeTab)) {
            appTitle.setText(LegacyText.localize("つながり"));
        } else if (TAB_SEARCH.equals(activeTab)) {
            appTitle.setText(LegacyText.localize("見つける"));
        } else {
            appTitle.setText(LegacyText.localize(
                    currentProfile == null ? "アカウント" : "プロフィール"));
        }
        appSubtitle.setVisibility(TAB_ACCOUNT.equals(activeTab) ? View.GONE : View.VISIBLE);
    }

    private void updateTabColors() {
        for (int i = 0; i < bottomTabs.getChildCount(); i++) {
            Button tab = (Button) bottomTabs.getChildAt(i);
            boolean selected = activeTab.equals(tab.getTag());
            tab.setTextColor(selected ? Color.rgb(93, 194, 238) : Color.rgb(205, 211, 217));
            tab.setBackgroundDrawable(gradient(selected
                            ? new int[] {Color.rgb(59, 67, 75), Color.rgb(35, 41, 48)}
                            : new int[] {Color.rgb(50, 56, 63), Color.rgb(33, 38, 44)},
                    Color.rgb(24, 28, 33), 0));
        }
    }

    private void renderHome() {
        screen.removeAllViews();
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading = sectionTitle("ホームフィード");
        toolbar.addView(heading, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        Button refresh = button("更新");
        refresh.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                loadHome(false);
            }
        });
        toolbar.addView(refresh, new LinearLayout.LayoutParams(dp(70), dp(38)));
        screen.addView(toolbar, matchWrap());

        LinearLayout sortRow = new LinearLayout(this);
        Button recent = button("新着順");
        recent.setTextColor(popularSort ? INK : BLUE);
        recent.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                popularSort = false;
                renderHome();
            }
        });
        sortRow.addView(recent, new LinearLayout.LayoutParams(0, dp(36), 1.0f));
        Button popular = button("反応数順");
        popular.setTextColor(popularSort ? BLUE : INK);
        popular.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                popularSort = true;
                renderHome();
            }
        });
        sortRow.addView(popular, new LinearLayout.LayoutParams(0, dp(36), 1.0f));
        screen.addView(sortRow, matchWrap());

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(1), dp(5), dp(1), dp(8));
        renderPosts(list, homePosts);
        scroll.addView(list, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        screen.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
    }

    private void renderSearch() {
        screen.removeAllViews();
        screen.addView(sectionTitle("見つける"), matchWrap());
        addDiscoverCategories(screen);
        if ("tag".equals(discoverCategory) && discoverTag.length() > 0) {
            TextView activeTag = bodyTextRaw(discoverTag
                    + LegacyText.localize("  ・保存済みフィード内の投稿"));
            activeTag.setPadding(dp(4), dp(2), dp(4), dp(3));
            screen.addView(activeTag, matchWrap());
        }
        LinearLayout typeRow = new LinearLayout(this);
        Button users = button("ユーザー");
        users.setTextColor(SEARCH_USERS.equals(searchMode) ? BLUE : INK);
        users.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                searchMode = SEARCH_USERS;
                renderSearch();
            }
        });
        typeRow.addView(users, new LinearLayout.LayoutParams(0, dp(38), 1.0f));
        Button posts = button("ツイート");
        posts.setTextColor(SEARCH_POSTS.equals(searchMode) ? BLUE : INK);
        posts.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                searchMode = SEARCH_POSTS;
                renderSearch();
            }
        });
        typeRow.addView(posts, new LinearLayout.LayoutParams(0, dp(38), 1.0f));
        screen.addView(typeRow, matchWrap());
        TextView searchNote = bodyText(
                "検索API停止中はフォロー先・読み込み済み投稿を検索します。"
                + " @ユーザー名はプロフィールを直接検索できます。");
        searchNote.setTextSize(11);
        searchNote.setPadding(dp(3), dp(3), dp(3), dp(4));
        screen.addView(searchNote, matchWrap());

        LinearLayout queryRow = new LinearLayout(this);
        queryRow.setGravity(Gravity.CENTER_VERTICAL);
        searchInput = new EditText(this);
        searchInput.setSingleLine(true);
        searchInput.setTextSize(14);
        searchInput.setHint(LegacyText.localize(SEARCH_USERS.equals(searchMode)
                ? "名前または @ユーザー名" : "ツイート内のキーワード"));
        searchInput.setInputType(InputType.TYPE_CLASS_TEXT);
        searchInput.setText(searchQuery);
        queryRow.addView(searchInput,
                new LinearLayout.LayoutParams(0, dp(42), 1.0f));
        Button submit = button("検索");
        submit.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                searchQuery = searchInput.getText().toString().trim();
                if (searchQuery.length() == 0) {
                    showError("検索語を入力してください。");
                    return;
                }
                if (SEARCH_USERS.equals(searchMode)) {
                    searchUsers(searchQuery);
                } else {
                    searchPosts(searchQuery);
                }
            }
        });
        queryRow.addView(submit, new LinearLayout.LayoutParams(dp(68), dp(42)));
        screen.addView(queryRow, matchWrap());

        ScrollView scroll = new ScrollView(this);
        LinearLayout results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        results.setPadding(dp(1), dp(6), dp(1), dp(8));
        if ("topics".equals(discoverCategory)) {
            addLocalTopics(results);
        } else if (!"all".equals(discoverCategory)) {
            results.addView(sectionTitle("保存済みフィード内の分類結果"), matchWrap());
            renderPosts(results, getDiscoverPosts());
        }
        if (SEARCH_USERS.equals(searchMode)) {
            if (searchUserResults.size() == 0 && localUserMatches.size() == 0) {
                results.addView(emptyCard(searchQuery.length() == 0
                        ? "ユーザー名またはツイートを検索できます。"
                        : "一致するユーザーが見つかりませんでした。"), matchWrap());
            }
            for (int i = 0; i < searchUserResults.size(); i++) {
                addUserCard(results, searchUserResults.get(i));
            }
            for (int i = 0; i < localUserMatches.size(); i++) {
                addLocalUserCard(results, localUserMatches.get(i));
            }
        } else {
            renderPosts(results, searchPostResults);
        }
        scroll.addView(results, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        screen.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
    }

    private void renderConnections() {
        screen.removeAllViews();
        screen.addView(sectionTitle("つながり"), matchWrap());
        TextView description = bodyText(
                "ホームに表示するため選択した公開アカウントです。"
                + "タップするとプロフィールを開きます。");
        description.setTextSize(12);
        description.setPadding(dp(4), dp(2), dp(4), dp(6));
        screen.addView(description, matchWrap());
        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(1), dp(3), dp(1), dp(8));
        LinkedHashSet<String> handles = new LinkedHashSet<String>();
        List<String> sources = getSourceAccounts();
        for (int i = 0; i < sources.size(); i++) {
            handles.add(sources.get(i));
            List<String> selected = getSelectedFollowing(sources.get(i));
            if (selected != null) handles.addAll(selected);
        }
        TextView count = bodyText("登録アカウント " + sources.size()
                + "件 ・ つながり " + (handles.size() - sources.size()) + "件");
        count.setTextSize(12);
        count.setPadding(dp(4), dp(2), dp(4), dp(6));
        list.addView(count, matchWrap());
        if (handles.isEmpty()) {
            list.addView(emptyCard("まだつながりがありません。"
                    + "アカウント設定から公開アカウントを追加してください。"), matchWrap());
        }
        for (final String handle : handles) {
            Button person = button((sources.contains(handle) ? "登録アカウント  " : "")
                    + "@" + handle);
            person.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
            person.setTextSize(14);
            LinearLayout.LayoutParams params = matchWrap();
            params.bottomMargin = dp(4);
            list.addView(person, params);
            person.setOnClickListener(new View.OnClickListener() {
                public void onClick(View view) {
                    loadProfile(handle);
                }
            });
        }
        scroll.addView(list, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        screen.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
    }

    private void addDiscoverCategories(LinearLayout parent) {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        addDiscoverCategory(row, "all", "すべて");
        addDiscoverCategory(row, "media", "画像");
        addDiscoverCategory(row, "replies", "返信");
        addDiscoverCategory(row, "quotes", "引用");
        addDiscoverCategory(row, "reposts", "リポスト");
        addDiscoverCategory(row, "bookmarks", "保存済み");
        addDiscoverCategory(row, "topics", "話題");
        scroll.addView(row);
        parent.addView(scroll, matchWrap());
    }

    private void addDiscoverCategory(LinearLayout row, final String category,
            String label) {
        Button choice = button(label);
        choice.setTextSize(11);
        choice.setTextColor(discoverCategory.equals(category) ? BLUE : INK);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
        params.rightMargin = dp(3);
        row.addView(choice, params);
        choice.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                discoverCategory = category;
                discoverTag = "";
                renderSearch();
            }
        });
    }

    private List<FxTwitterApi.Post> getDiscoverPosts() {
        List<FxTwitterApi.Post> source = "bookmarks".equals(discoverCategory)
                ? getBookmarkedPosts() : homePosts;
        List<FxTwitterApi.Post> filtered = new ArrayList<FxTwitterApi.Post>();
        for (int i = 0; i < source.size(); i++) {
            FxTwitterApi.Post post = source.get(i);
            boolean include = "media".equals(discoverCategory)
                    ? post.photoUrls.size() > 0
                    : "replies".equals(discoverCategory)
                        ? post.replyingToHandle.length() > 0
                        : "quotes".equals(discoverCategory)
                            ? post.quotedPost != null || post.quotedPostMessage.length() > 0
                            : "reposts".equals(discoverCategory)
                                ? post.repostedByName.length() > 0
                                        || post.repostedByHandle.length() > 0
                                : "bookmarks".equals(discoverCategory)
                                    ? true
                                    : "tag".equals(discoverCategory)
                                        && post.text.toLowerCase(Locale.US)
                                                .contains(discoverTag.toLowerCase(Locale.US));
            if (include) filtered.add(post);
        }
        return filtered;
    }

    private void addLocalTopics(LinearLayout parent) {
        Map<String, Integer> counts = new HashMap<String, Integer>();
        addTopicsFromPosts(counts, homePosts);
        List<FxTwitterApi.Post> saved = getBookmarkedPosts();
        addTopicsFromPosts(counts, saved);
        currentTopicCounts = counts;
        List<String> topics = new ArrayList<String>(counts.keySet());
        Collections.sort(topics, new Comparator<String>() {
            public int compare(String left, String right) {
                int leftCount = countTopic(left);
                int rightCount = countTopic(right);
                return leftCount == rightCount
                        ? left.compareToIgnoreCase(right) : rightCount - leftCount;
            }
        });
        if (topics.size() == 0) {
            parent.addView(emptyCard("話題を抽出できる投稿がまだありません。"), matchWrap());
            return;
        }
        int limit = Math.min(12, topics.size());
        for (int i = 0; i < limit; i++) {
            final String topic = topics.get(i);
            Button item = buttonRaw(topic + "   " + countTopic(topic)
                    + LegacyText.localize("件"));
            item.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams params = matchWrap();
            params.bottomMargin = dp(3);
            parent.addView(item, params);
            item.setOnClickListener(new View.OnClickListener() {
                public void onClick(View view) {
                    discoverCategory = "tag";
                    discoverTag = topic;
                    renderSearch();
                }
            });
        }
        TextView note = bodyText("表示中のホーム／保存済み投稿から集計したローカル話題です。");
        note.setTextSize(10);
        note.setPadding(dp(3), dp(4), dp(3), dp(2));
        parent.addView(note, matchWrap());
    }

    private void addTopicsFromPosts(Map<String, Integer> counts,
            List<FxTwitterApi.Post> posts) {
        for (int i = 0; i < posts.size(); i++) {
            String text = posts.get(i).text;
            for (int at = text.indexOf('#'); at >= 0 && at < text.length();
                    at = text.indexOf('#', at + 1)) {
                int end = at + 1;
                while (end < text.length()) {
                    char character = text.charAt(end);
                    if (!Character.isLetterOrDigit(character) && character != '_') break;
                    end++;
                }
                if (end > at + 1) {
                    String topic = text.substring(at, end);
                    Integer oldCount = counts.get(topic);
                    counts.put(topic, oldCount == null ? 1 : oldCount + 1);
                }
            }
        }
    }

    private int countTopic(String topic) {
        Integer count = currentTopicCounts.get(topic);
        return count == null ? 0 : count;
    }

    private void renderAccount() {
        transientScreen = "";
        updateHeaderTitle();
        screen.removeAllViews();
        LinearLayout accountToolbar = new LinearLayout(this);
        accountToolbar.setGravity(Gravity.CENTER_VERTICAL);
        accountToolbar.addView(sectionTitle(currentProfile == null
                ? "アカウント" : "プロフィール"), new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        Button settings = button("設定");
        settings.setTextSize(11);
        settings.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                renderSettings();
            }
        });
        accountToolbar.addView(settings, new LinearLayout.LayoutParams(dp(66), dp(36)));
        screen.addView(accountToolbar, matchWrap());

        LinearLayout lookup = new LinearLayout(this);
        lookup.setGravity(Gravity.CENTER_VERTICAL);
        profileInput = new EditText(this);
        profileInput.setSingleLine(true);
        profileInput.setTextSize(13);
        profileInput.setHint(LegacyText.localize("@ユーザー名"));
        profileInput.setInputType(InputType.TYPE_CLASS_TEXT);
        if (currentProfile != null) profileInput.setText("@" + currentProfile.handle);
        lookup.addView(profileInput, new LinearLayout.LayoutParams(0, dp(42), 1.0f));
        Button open = button("表示");
        open.setTextSize(11);
        open.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                String handle = normalizeHandle(profileInput.getText().toString());
                if (handle.length() == 0) {
                    showError("公開ユーザー名を入力してください。");
                } else {
                    loadProfile(handle);
                }
            }
        });
        lookup.addView(open, new LinearLayout.LayoutParams(dp(70), dp(42)));
        screen.addView(lookup, matchWrap());

        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(1), dp(5), dp(1), dp(8));
        if (currentProfile == null) {
            content.addView(sectionTitle("ホームアカウント"), matchWrap());
            List<String> handles = getSourceAccounts();
            for (int i = 0; i < handles.size(); i++) {
                addLocalUserCard(content, handles.get(i));
            }
            if (handles.size() == 0) {
                content.addView(emptyCard("ユーザー名を入力して公開プロフィールを表示できます。"),
                        matchWrap());
            }
        } else {
            content.addView(profileCard(currentProfile), matchWrap());
            addProfileCategories(content);
            renderPosts(content, getProfilePosts());
            Button refresh = button("投稿を更新");
            refresh.setOnClickListener(new View.OnClickListener() {
                public void onClick(View view) {
                    loadProfile(currentProfile.handle);
                }
            });
            content.addView(refresh, matchWrap());
        }
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        screen.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
    }

    private void addProfileCategories(LinearLayout parent) {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        addProfileCategory(row, "all", "ツイート");
        addProfileCategory(row, "media", "画像");
        addProfileCategory(row, "replies", "返信");
        addProfileCategory(row, "quotes", "引用");
        addProfileCategory(row, "reposts", "リポスト");
        scroll.addView(row);
        parent.addView(scroll, matchWrap());
    }

    private void addProfileCategory(LinearLayout parent, final String category,
            String label) {
        Button choice = button(label);
        choice.setTextSize(11);
        choice.setTextColor(profileCategory.equals(category) ? BLUE : INK);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
        params.rightMargin = dp(3);
        parent.addView(choice, params);
        choice.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                profileCategory = category;
                renderAccount();
            }
        });
    }

    private List<FxTwitterApi.Post> getProfilePosts() {
        List<FxTwitterApi.Post> result = new ArrayList<FxTwitterApi.Post>();
        for (int i = 0; i < profilePosts.size(); i++) {
            FxTwitterApi.Post post = profilePosts.get(i);
            boolean include = "all".equals(profileCategory)
                    || ("media".equals(profileCategory) && post.photoUrls.size() > 0)
                    || ("replies".equals(profileCategory)
                            && post.replyingToHandle.length() > 0)
                    || ("quotes".equals(profileCategory)
                            && (post.quotedPost != null
                                    || post.quotedPostMessage.length() > 0))
                    || ("reposts".equals(profileCategory)
                            && (post.repostedByName.length() > 0
                                    || post.repostedByHandle.length() > 0));
            if (include) result.add(post);
        }
        return result;
    }

    private void renderSettings() {
        transientScreen = "settings";
        appTitle.setText(LegacyText.localize("設定"));
        appSubtitle.setVisibility(View.GONE);
        screen.removeAllViews();
        LinearLayout settingsToolbar = new LinearLayout(this);
        settingsToolbar.setGravity(Gravity.CENTER_VERTICAL);
        Button accountBack = button("戻る");
        accountBack.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                showTab(TAB_ACCOUNT);
            }
        });
        settingsToolbar.addView(accountBack, new LinearLayout.LayoutParams(dp(68), dp(38)));
        settingsToolbar.addView(sectionTitle("設定"), matchWrap());
        screen.addView(settingsToolbar, matchWrap());
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(1), dp(3), dp(1), dp(8));

        content.addView(sectionTitle("自動同期"), matchWrap());
        TextView syncInfo = bodyText(
                "アプリを開いている間だけ、設定した間隔でホームを更新します。");
        syncInfo.setPadding(dp(4), dp(3), dp(4), dp(6));
        content.addView(syncInfo, matchWrap());
        LinearLayout intervals = new LinearLayout(this);
        int[] values = new int[] {0, 15, 30, 60};
        String[] labels = new String[] {"オフ", "15分", "30分", "1時間"};
        int selected = getSyncInterval();
        for (int i = 0; i < values.length; i++) {
            final int minutes = values[i];
            Button choice = button(labels[i]);
            choice.setTextColor(selected == minutes ? BLUE : INK);
            choice.setOnClickListener(new View.OnClickListener() {
                public void onClick(View view) {
                    saveSyncInterval(minutes);
                }
            });
            intervals.addView(choice, new LinearLayout.LayoutParams(0, dp(38), 1.0f));
        }
        content.addView(intervals, matchWrap());

        ApiUsage.Snapshot usage = ApiUsage.getSnapshot(this);
        content.addView(sectionTitle("FxTwitter API使用状況 (今日)"), matchWrap());
        ProgressBar usageBar = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        usageBar.setMax(API_USAGE_BAR_SCALE);
        usageBar.setProgress(Math.min(usage.total, API_USAGE_BAR_SCALE));
        content.addView(usageBar, matchWrap());
        TextView usageText = bodyText(usage.total + " リクエスト  / "
                + API_USAGE_BAR_SCALE + "回の表示目安 (公式の上限・残量ではありません)\n"
                + "投稿 " + usage.timelines + " ・フォロー " + usage.follows
                + " ・詳細/返信 " + usage.details + " ・検索 " + usage.searches
                + " ・プロフィール " + usage.profiles);
        usageText.setPadding(dp(4), dp(3), dp(4), dp(5));
        content.addView(usageText, matchWrap());
        Button refreshUsage = button("使用量を更新");
        refreshUsage.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                ApiUsage.flush(MainActivity.this);
                renderSettings();
            }
        });
        content.addView(refreshUsage, matchWrap());

        content.addView(sectionTitle("API節約設定"), matchWrap());
        TextView cacheInfo = bodyText(
                "キャッシュ時間は同じ投稿一覧・返信の再取得を減らします。"
                + "0分は毎回取得し、長いほど表示が古くなる場合があります。");
        cacheInfo.setPadding(dp(4), dp(3), dp(4), dp(4));
        content.addView(cacheInfo, matchWrap());
        LinearLayout cacheChoices = new LinearLayout(this);
        int[] cacheValues = new int[] {0, 5, 15, 30};
        String[] cacheLabels = new String[] {"0分", "5分", "15分", "30分"};
        int cacheSelected = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt(CACHE_INTERVAL_KEY, 5);
        for (int i = 0; i < cacheValues.length; i++) {
            final int minutes = cacheValues[i];
            Button choice = button(cacheLabels[i]);
            choice.setTextColor(cacheSelected == minutes ? BLUE : INK);
            choice.setOnClickListener(new View.OnClickListener() {
                public void onClick(View view) {
                    saveIntegerSetting(CACHE_INTERVAL_KEY, minutes, "キャッシュ時間");
                }
            });
            cacheChoices.addView(choice, new LinearLayout.LayoutParams(0, dp(38), 1.0f));
        }
        content.addView(cacheChoices, matchWrap());
        TextView postCountInfo = bodyText(
                "フォロー先ごとの取得件数を減らすと通信データ量を抑えられますが、"
                + "リクエスト数は基本的に減りません。");
        postCountInfo.setPadding(dp(4), dp(4), dp(4), dp(4));
        content.addView(postCountInfo, matchWrap());
        LinearLayout postCountChoices = new LinearLayout(this);
        int[] postCounts = new int[] {3, 5, 10};
        int selectedPostCount = getPostsPerFollowee();
        for (int i = 0; i < postCounts.length; i++) {
            final int count = postCounts[i];
            Button choice = button(count + "件");
            choice.setTextColor(selectedPostCount == count ? BLUE : INK);
            choice.setOnClickListener(new View.OnClickListener() {
                public void onClick(View view) {
                    saveIntegerSetting(POSTS_PER_FOLLOWEE_KEY, count, "投稿取得件数");
                }
            });
            postCountChoices.addView(choice, new LinearLayout.LayoutParams(0, dp(38), 1.0f));
        }
        content.addView(postCountChoices, matchWrap());

        content.addView(sectionTitle("投稿通知の監視"), matchWrap());
        TextView monitorInfo = bodyText(
                "選択した公開アカウントを定期確認します。初回確認では通知せず、"
                + "次回以降に見つかった新しい投稿を通知します。");
        monitorInfo.setPadding(dp(4), dp(3), dp(4), dp(4));
        content.addView(monitorInfo, matchWrap());
        LinearLayout monitorIntervals = new LinearLayout(this);
        int[] monitorValues = new int[] {0, 15, 30, 60};
        String[] monitorLabels = new String[] {"オフ", "15分", "30分", "1時間"};
        int monitorSelected = getMonitorInterval();
        for (int i = 0; i < monitorValues.length; i++) {
            final int minutes = monitorValues[i];
            Button choice = button(monitorLabels[i]);
            choice.setTextColor(monitorSelected == minutes ? BLUE : INK);
            choice.setOnClickListener(new View.OnClickListener() {
                public void onClick(View view) {
                    saveMonitorInterval(minutes);
                }
            });
            monitorIntervals.addView(choice,
                    new LinearLayout.LayoutParams(0, dp(38), 1.0f));
        }
        content.addView(monitorIntervals, matchWrap());
        final EditText monitorInput = new EditText(this);
        monitorInput.setSingleLine(true);
        monitorInput.setHint(LegacyText.localize("監視する公開ユーザー名"));
        monitorInput.setInputType(InputType.TYPE_CLASS_TEXT);
        content.addView(monitorInput, matchWrap());
        Button addMonitor = button("監視対象を追加");
        addMonitor.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                String handle = normalizeHandle(monitorInput.getText().toString());
                if (handle.length() == 0) {
                    showError("有効な公開ユーザー名を入力してください。");
                } else if (isMonitoredAccount(handle)) {
                    showError("このアカウントはすでに監視しています。");
                } else if (getMonitorAccounts().size() >= MAX_MONITORED_ACCOUNTS) {
                    showError("監視できるアカウントは10件までです。");
                } else {
                    showLoading("公開プロフィールを確認中…");
                    startLoad("monitor_add", handle, false);
                }
            }
        });
        content.addView(addMonitor, matchWrap());
        List<String> monitored = getMonitorAccounts();
        if (monitored.size() == 0) {
            content.addView(emptyCard("監視対象はありません。"), matchWrap());
        }
        for (int i = 0; i < monitored.size(); i++) {
            addMonitorSettingsRow(content, monitored.get(i));
        }

        content.addView(sectionTitle("ホームの元アカウント"), matchWrap());
        List<String> sources = getSourceAccounts();
        if (sources.size() == 0) {
            content.addView(emptyCard("まだアカウントが設定されていません。"), matchWrap());
        }
        for (int i = 0; i < sources.size(); i++) {
            addSourceSettingsRow(content, sources.get(i));
        }
        Button addAccount = button("アカウントを追加");
        addAccount.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                startWizard(TAB_ACCOUNT, "");
            }
        });
        content.addView(addAccount, matchWrap());

        TextView privacy = bodyText(
                "公開アカウントの情報だけを使用します。Xログイン情報は保存しません。");
        privacy.setPadding(dp(5), dp(10), dp(5), dp(8));
        content.addView(privacy, matchWrap());
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        screen.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
    }

    private void addSourceSettingsRow(LinearLayout parent, final String handle) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(7), dp(4), dp(4), dp(4));
        row.setBackgroundDrawable(cardBackground());
        TextView label = bodyText("@" + handle + "\n"
                + getFollowingCountText(handle) + " フォロー先");
        row.addView(label, new LinearLayout.LayoutParams(0, dp(48), 1.0f));
        Button edit = button("選択");
        edit.setTextSize(11);
        edit.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                startWizard(TAB_ACCOUNT, handle);
            }
        });
        row.addView(edit, new LinearLayout.LayoutParams(dp(62), dp(38)));
        Button remove = button("削除");
        remove.setTextSize(11);
        remove.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                confirmRemoveSource(handle);
            }
        });
        row.addView(remove, new LinearLayout.LayoutParams(dp(62), dp(38)));
        LinearLayout.LayoutParams params = matchWrap();
        params.bottomMargin = dp(5);
        parent.addView(row, params);
    }

    private void addMonitorSettingsRow(LinearLayout parent, final String handle) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(7), dp(4), dp(4), dp(4));
        row.setBackgroundDrawable(cardBackground());
        TextView label = bodyText("@" + handle);
        row.addView(label, new LinearLayout.LayoutParams(0, dp(42), 1.0f));
        Button remove = button("解除");
        remove.setTextSize(11);
        remove.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                removeMonitoredAccount(handle);
            }
        });
        row.addView(remove, new LinearLayout.LayoutParams(dp(62), dp(38)));
        LinearLayout.LayoutParams params = matchWrap();
        params.bottomMargin = dp(5);
        parent.addView(row, params);
    }

    private void addMonitoredAccount(String handle) {
        List<String> monitored = getMonitorAccounts();
        if (!isMonitoredAccount(handle)) {
            monitored.add(handle);
            if (!saveMonitorAccounts(monitored)) {
                showError("監視対象を保存できませんでした。");
                return;
            }
        }
        PostMonitorScheduler.schedule(this);
        if (getMonitorInterval() > 0) {
            startService(new Intent(this, PostMonitorService.class));
        }
        renderSettings();
        showNotice("@" + handle + " を監視対象に追加しました。", false);
    }

    private void removeMonitoredAccount(final String handle) {
        new AlertDialog.Builder(this)
                .setTitle(LegacyText.localize("監視対象を解除"))
                .setMessage(LegacyText.localize(
                        "@" + handle + " の投稿監視を解除しますか？"))
                .setPositiveButton(LegacyText.localize("解除"),
                        new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        List<String> monitored = getMonitorAccounts();
                        for (int i = monitored.size() - 1; i >= 0; i--) {
                            if (monitored.get(i).equalsIgnoreCase(handle)) {
                                monitored.remove(i);
                            }
                        }
                        if (!saveMonitorAccounts(monitored)) {
                            showError("監視対象を保存できませんでした。");
                            return;
                        }
                        boolean stateRemoved = getSharedPreferences(PREFS, MODE_PRIVATE)
                                .edit()
                                .remove("monitor_last_" + handle.toLowerCase(Locale.US))
                                .commit();
                        if (!stateRemoved) {
                            showError("監視状態を削除できませんでした。");
                            return;
                        }
                        PostMonitorScheduler.schedule(MainActivity.this);
                        renderSettings();
                    }
                })
                .setNegativeButton(LegacyText.localize("キャンセル"), null)
                .show();
    }

    private void startWizard(String returnTab, String initialOwner) {
        setupWizard = true;
        transientScreen = "";
        wizardReturnTab = returnTab;
        wizardOwner = initialOwner;
        bottomTabs.setVisibility(View.GONE);
        renderWizard();
    }

    private void renderWizard() {
        screen.removeAllViews();
        screen.addView(sectionTitle(wizardOwner.length() == 0
                ? "初期設定" : "ホームアカウント設定"), matchWrap());
        TextView instructions = bodyText(
                "公開アカウント名を入力するとフォロー一覧を読み込みます。"
                + "表示したいフォロー先を選択してホームに追加してください。");
        instructions.setPadding(dp(4), dp(4), dp(4), dp(8));
        screen.addView(instructions, matchWrap());
        wizardInput = new EditText(this);
        wizardInput.setSingleLine(true);
        wizardInput.setTextSize(15);
        wizardInput.setHint(LegacyText.localize("@your_account"));
        wizardInput.setInputType(InputType.TYPE_CLASS_TEXT);
        if (wizardOwner.length() > 0) {
            wizardInput.setText(wizardOwner);
        }
        screen.addView(wizardInput, matchWrap());
        Button next = button("フォロー一覧を読み込む");
        next.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                String handle = normalizeHandle(wizardInput.getText().toString());
                if (handle.length() == 0) {
                    showError("公開アカウント名を入力してください。");
                } else {
                    loadFollowingForSelection(handle);
                }
            }
        });
        screen.addView(next, matchWrap());
        if (getSourceAccounts().size() > 0) {
            Button cancel = button("キャンセル");
            cancel.setOnClickListener(new View.OnClickListener() {
                public void onClick(View view) {
                    showTab(wizardReturnTab);
                }
            });
            screen.addView(cancel, matchWrap());
        }
    }

    private void renderFollowingSelection() {
        screen.removeAllViews();
        screen.addView(sectionTitle("ホームに表示するフォロー先"), matchWrap());
        TextView owner = bodyText("@" + wizardOwner + " の公開フォロー一覧");
        owner.setPadding(dp(4), dp(3), dp(4), dp(5));
        screen.addView(owner, matchWrap());

        LinearLayout selectButtons = new LinearLayout(this);
        Button all = button("全選択");
        all.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                setFollowChecks(true);
            }
        });
        selectButtons.addView(all, new LinearLayout.LayoutParams(0, dp(36), 1.0f));
        Button none = button("全解除");
        none.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                setFollowChecks(false);
            }
        });
        selectButtons.addView(none, new LinearLayout.LayoutParams(0, dp(36), 1.0f));
        screen.addView(selectButtons, matchWrap());

        ScrollView scroll = new ScrollView(this);
        followSelectionList = new LinearLayout(this);
        followSelectionList.setOrientation(LinearLayout.VERTICAL);
        List<String> saved = getSelectedFollowing(wizardOwner);
        Set<String> selected = saved == null ? null : new HashSet<String>(saved);
        followChecks.clear();
        for (int i = 0; i < selectionProfiles.size(); i++) {
            FxTwitterApi.Profile profile = selectionProfiles.get(i);
            CheckBox check = new CheckBox(this);
            check.setText(profile.name + "  @" + profile.handle);
            check.setTextColor(INK);
            check.setTextSize(13);
            check.setChecked(selected == null || selected.contains(profile.handle));
            followChecks.add(check);
            followSelectionList.addView(check, matchWrap());
        }
        if (selectionProfiles.size() == 0) {
            followSelectionList.addView(emptyCard("公開フォロー先が見つかりませんでした。"),
                    matchWrap());
        }
        scroll.addView(followSelectionList, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        screen.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));

        Button save = button("選択を保存");
        save.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                saveFollowingSelection();
            }
        });
        screen.addView(save, matchWrap());
        Button back = button("戻る");
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                renderWizard();
            }
        });
        screen.addView(back, matchWrap());
    }

    private void setFollowChecks(boolean checked) {
        for (int i = 0; i < followChecks.size(); i++) {
            followChecks.get(i).setChecked(checked);
        }
    }

    private void saveFollowingSelection() {
        List<String> selected = new ArrayList<String>();
        for (int i = 0; i < followChecks.size(); i++) {
            if (followChecks.get(i).isChecked()) {
                selected.add(selectionProfiles.get(i).handle);
            }
        }
        if (selected.size() == 0) {
            showError("ホームに表示するフォロー先を1件以上選択してください。");
            return;
        }
        List<String> sources = getSourceAccounts();
        if (!sources.contains(wizardOwner)) {
            if (sources.size() >= MAX_ACCOUNTS) {
                showError("登録できるホームアカウントは8件までです。");
                return;
            }
            sources.add(wizardOwner);
        }
        if (!saveSourceAccounts(sources)
                || !saveSelectedFollowing(wizardOwner, selected)) {
            showError("設定を保存できませんでした。");
            return;
        }
        String returnTab = wizardReturnTab;
        setupWizard = false;
        bottomTabs.setVisibility(View.VISIBLE);
        showTab(returnTab);
        if (TAB_HOME.equals(returnTab)) {
            loadHome(false);
        }
    }

    private void loadFollowingForSelection(String handle) {
        wizardOwner = handle;
        showLoading("@" + handle + " の公開フォロー一覧を取得中…");
        startLoad("following", handle, false);
    }

    private void loadHome(boolean automatic) {
        if (getSourceAccounts().size() == 0) {
            startWizard(TAB_HOME, "");
            return;
        }
        if (!automatic) {
            showLoading(homePosts.size() > 0
                    ? "保存済みフィードを表示しながら更新中…"
                    : "ホームフィードを更新中…");
        }
        startLoad("home", "", automatic);
    }

    private void loadProfile(String handle) {
        loadProfile(handle, null);
    }

    private void loadProfile(String handle, FxTwitterApi.Post profileSeed) {
        if (currentProfile == null
                || !currentProfile.handle.equalsIgnoreCase(normalizeHandle(handle))) {
            profileCategory = "all";
        }
        activeTab = TAB_ACCOUNT;
        transientScreen = "";
        bottomTabs.setVisibility(View.VISIBLE);
        headerBar.setVisibility(View.VISIBLE);
        updateHeaderTitle();
        updateTabColors();
        showLoading("@" + handle + " を読み込み中…");
        startLoad("profile", handle, false, "", profileSeed);
    }

    private void loadDetail(FxTwitterApi.Post post) {
        showLoading("投稿詳細を読み込み中…");
        startLoad("detail", post.id, false);
    }

    private void loadMoreReplies() {
        if (currentDetail != null && replyCursor.length() > 0) {
            showLoading("返信を読み込み中…");
            startLoad("more_replies", currentDetail.id, false, replyCursor);
        }
    }

    private void searchUsers(String query) {
        showLoading("ユーザーを検索中…");
        startLoad("search_users", query, false);
    }

    private void searchPosts(String query) {
        showLoading("ツイートを検索中…");
        startLoad("search_posts", query, false);
    }

    private void startLoad(String mode, String value, boolean automatic) {
        startLoad(mode, value, automatic, "", null);
    }

    private void startLoad(String mode, String value, boolean automatic, String cursor) {
        startLoad(mode, value, automatic, cursor, null);
    }

    private void startLoad(String mode, String value, boolean automatic, String cursor,
            FxTwitterApi.Post profileSeed) {
        if (activeTask != null) {
            activeTask.cancel(true);
        }
        activeTask = new LoadTask(mode, value, automatic, cursor, profileSeed);
        activeTask.execute(value);
    }

    private final class LoadTask extends AsyncTask<String, String, LoadResult> {
        private final String mode;
        private final String value;
        private final boolean automatic;
        private final String cursor;
        private final FxTwitterApi.Post profileSeed;
        private final List<FxTwitterApi.Post> localPosts;

        LoadTask(String mode, String value, boolean automatic, String cursor,
                FxTwitterApi.Post profileSeed) {
            this.mode = mode;
            this.value = value;
            this.automatic = automatic;
            this.cursor = cursor == null ? "" : cursor;
            this.profileSeed = profileSeed;
            localPosts = new ArrayList<FxTwitterApi.Post>(homePosts);
        }

        protected LoadResult doInBackground(String... args) {
            LoadResult result = new LoadResult();
            result.mode = mode;
            result.automatic = automatic;
            try {
                if ("home".equals(mode)) {
                    loadHomePosts(result);
                } else if ("following".equals(mode)) {
                    result.profile = api.getProfile(value);
                    result.following = api.getFollowing(result.profile.handle, null);
                } else if ("profile".equals(mode)) {
                    loadProfileData(result);
                } else if ("detail".equals(mode)) {
                    try {
                        result.conversation = api.getConversation(value, null);
                        result.post = result.conversation.status;
                        result.posts = result.conversation.replies;
                        result.replyCursor = result.conversation.nextCursor;
                    } catch (Exception exception) {
                        result.post = api.getPost(value);
                        result.warning = "返信を取得できませんでした: "
                                + safeMessage(exception);
                    }
                } else if ("more_replies".equals(mode)) {
                    result.conversation = api.getConversation(value, cursor);
                    result.posts = result.conversation.replies;
                    result.replyCursor = result.conversation.nextCursor;
                } else if ("monitor_add".equals(mode)) {
                    result.profile = api.getProfile(value);
                } else if ("search_users".equals(mode)) {
                    loadUserSearch(result);
                } else if ("search_posts".equals(mode)) {
                    loadPostSearch(result);
                }
            } catch (Exception exception) {
                result.error = safeMessage(exception);
            }
            return result;
        }

        private void loadHomePosts(LoadResult result) throws Exception {
            LinkedHashSet<String> selectedHandles = new LinkedHashSet<String>();
            List<String> sources = getSourceAccounts();
            for (int i = 0; i < sources.size(); i++) {
                if (isCancelled()) return;
                String source = sources.get(i);
                List<String> configured = getSelectedFollowing(source);
                if (configured == null) {
                    FxTwitterApi.FollowingPage page = api.getFollowing(source, null);
                    configured = profileHandles(page.profiles);
                    if (page.nextCursor.length() > 0) {
                        result.warning = "フォロー一覧は各アカウント先頭100件までです。";
                    }
                }
                for (int j = 0; j < configured.size(); j++) {
                    String handle = normalizeHandle(configured.get(j));
                    if (handle.length() > 0 && !source.equalsIgnoreCase(handle)) {
                        selectedHandles.add(handle);
                    }
                }
            }

            if (selectedHandles.size() > MAX_FOLLOWING_PER_REFRESH) {
                result.warning = "更新対象は先頭" + MAX_FOLLOWING_PER_REFRESH
                        + "フォロー先までです。";
            }
            List<String> handles = new ArrayList<String>(selectedHandles);
            int total = Math.min(handles.size(), MAX_FOLLOWING_PER_REFRESH);
            result.posts = new ArrayList<FxTwitterApi.Post>();
            if (total == 0) {
                if (localPosts.size() > 0) {
                    result.posts = new ArrayList<FxTwitterApi.Post>(localPosts);
                    result.warning = "表示対象がありません。前回のフィードを保持しています。";
                } else {
                    result.error = "ホームに表示するフォロー先がありません。設定を確認してください。";
                }
                return;
            }
            Set<String> seenPostIds = new HashSet<String>();
            List<String> failed = new ArrayList<String>();
            CompletionService<TimelineFetchResult> completion =
                    new ExecutorCompletionService<TimelineFetchResult>(TIMELINE_EXECUTOR);
            List<Future<TimelineFetchResult>> futures =
                    new ArrayList<Future<TimelineFetchResult>>();
            final int postCount = getPostsPerFollowee();
            int completed = 0;
            boolean allCompleted = false;
            try {
                for (int i = 0; i < total && !isCancelled(); i++) {
                    final String handle = handles.get(i);
                    futures.add(completion.submit(new Callable<TimelineFetchResult>() {
                        public TimelineFetchResult call() {
                            TimelineFetchResult fetch = new TimelineFetchResult();
                            fetch.handle = handle;
                            try {
                                fetch.posts = api.getPosts(handle, postCount);
                            } catch (Exception exception) {
                                fetch.error = safeMessage(exception);
                            }
                            return fetch;
                        }
                    }));
                }
                while (completed < futures.size() && !isCancelled()) {
                    TimelineFetchResult fetch = completion.take().get();
                    completed++;
                    publishProgress("投稿取得 " + completed + "/" + total
                            + "  @" + fetch.handle);
                    if (fetch.error != null) {
                        if (failed.size() < 5) {
                            failed.add("@" + fetch.handle + ": " + fetch.error);
                        }
                    } else if (fetch.posts != null) {
                        for (int j = 0; j < fetch.posts.size(); j++) {
                            FxTwitterApi.Post post = fetch.posts.get(j);
                            if (seenPostIds.add(post.id)) {
                                result.posts.add(post);
                            }
                        }
                    }
                }
                allCompleted = completed == futures.size();
            } finally {
                if (!allCompleted || isCancelled()) {
                    for (int i = 0; i < futures.size(); i++) {
                        futures.get(i).cancel(true);
                    }
                }
            }
            if (failed.size() > 0) {
                String message = "取得失敗: " + join(failed, " / ");
                result.warning = result.warning == null
                        ? message : result.warning + " " + message;
            }
            if (failed.size() > 0 && localPosts.size() > 0) {
                mergePosts(result.posts, localPosts);
                result.warning += " 取得済みの前回投稿も保持しています。";
            }
            if (result.posts.size() == 0 && localPosts.size() > 0) {
                result.posts = new ArrayList<FxTwitterApi.Post>(localPosts);
                if (result.warning == null) {
                    result.warning = "新しい投稿を取得できなかったため、前回のフィードを保持しています。";
                } else {
                    result.warning += " 前回のフィードを保持しています。";
                }
            } else if (result.posts.size() == 0) {
                result.error = result.warning == null
                        ? "フォロー先の公開投稿を取得できませんでした。"
                        : result.warning;
            }
        }

        private void loadProfileData(final LoadResult result) throws Exception {
            final String handle = value;
            Future<FxTwitterApi.Profile> profileFuture =
                    TIMELINE_EXECUTOR.submit(new Callable<FxTwitterApi.Profile>() {
                        public FxTwitterApi.Profile call() throws Exception {
                            return api.getProfile(handle);
                        }
                    });
            Future<List<FxTwitterApi.Post>> postsFuture =
                    TIMELINE_EXECUTOR.submit(new Callable<List<FxTwitterApi.Post>>() {
                        public List<FxTwitterApi.Post> call() throws Exception {
                            return api.getPosts(handle);
                        }
                    });
            Exception profileFailure = null;
            Exception postsFailure = null;
            boolean bothCompleted = false;
            try {
                try {
                    result.profile = profileFuture.get();
                } catch (java.util.concurrent.ExecutionException exception) {
                    profileFailure = asException(exception.getCause());
                }
                try {
                    result.posts = postsFuture.get();
                } catch (java.util.concurrent.ExecutionException exception) {
                    postsFailure = asException(exception.getCause());
                }
                bothCompleted = true;
            } finally {
                if (isCancelled() || !bothCompleted) {
                    profileFuture.cancel(true);
                    postsFuture.cancel(true);
                }
            }
            if (result.profile == null) {
                FxTwitterApi.Post seed = result.posts != null && result.posts.size() > 0
                        ? result.posts.get(0) : profileSeed;
                result.profile = seed == null
                        ? new FxTwitterApi.Profile(handle, handle, "")
                        : new FxTwitterApi.Profile(seed.authorHandle,
                                seed.authorName, seed.authorAvatarUrl);
            }
            if (profileFailure != null) {
                result.warning = "プロフィール情報を取得できませんでした: "
                        + safeMessage(profileFailure);
            }
            if (postsFailure != null) {
                String warning = "投稿一覧を取得できませんでした: "
                        + safeMessage(postsFailure);
                result.warning = result.warning == null
                        ? warning : result.warning + " " + warning;
                result.posts = new ArrayList<FxTwitterApi.Post>();
            }
        }

        private Exception asException(Throwable cause) {
            return cause instanceof Exception
                    ? (Exception) cause : new Exception(cause);
        }

        private void mergePosts(List<FxTwitterApi.Post> target,
                List<FxTwitterApi.Post> additional) {
            Set<String> ids = new HashSet<String>();
            for (int i = 0; i < target.size(); i++) ids.add(target.get(i).id);
            for (int i = 0; i < additional.size(); i++) {
                FxTwitterApi.Post post = additional.get(i);
                if (ids.add(post.id)) target.add(post);
            }
        }

        private void loadUserSearch(LoadResult result) throws Exception {
            if (value.startsWith("@")) {
                result.users = new ArrayList<FxTwitterApi.Profile>();
                result.users.add(api.getProfile(value));
                return;
            }
            try {
                result.users = api.searchUsers(value, 30);
            } catch (Exception exception) {
                result.localHandles = findLocalHandles(value);
                result.warning = "FxTwitterのユーザー検索に失敗したため、"
                        + "登録したフォロー先から候補を表示しています: "
                        + safeMessage(exception);
            }
        }

        private void loadPostSearch(LoadResult result) throws Exception {
            try {
                result.posts = api.searchPosts(value, 30);
            } catch (Exception exception) {
                result.posts = findLocalPosts(localPosts, value);
                result.warning = "FxTwitterのツイート検索に失敗したため、"
                        + "読み込み済みホーム投稿から検索しました: "
                        + safeMessage(exception);
            }
        }

        protected void onProgressUpdate(String... messages) {
            if (messages.length > 0 && TAB_HOME.equals(activeTab) && !automatic) {
                setNotice(messages[0], false);
            }
        }

        protected void onPostExecute(LoadResult result) {
            if (activeTask != this) return;
            activeTask = null;
            progress.setVisibility(View.GONE);
            clearNoticeNow();
            if (result.error != null) {
                showError(result.error);
                return;
            }
            if ("home".equals(result.mode)) {
                homePosts = result.posts == null
                        ? new ArrayList<FxTwitterApi.Post>() : result.posts;
                if (homePosts.size() > 0) saveHomeCache(homePosts);
                if (TAB_HOME.equals(activeTab)) renderHome();
            } else if ("profile".equals(result.mode)) {
                currentProfile = result.profile;
                profilePosts = result.posts == null
                        ? new ArrayList<FxTwitterApi.Post>() : result.posts;
                if (TAB_ACCOUNT.equals(activeTab)) renderAccount();
            } else if ("detail".equals(result.mode)) {
                currentDetail = result.post;
                currentReplies = result.posts == null
                        ? new ArrayList<FxTwitterApi.Post>()
                        : new ArrayList<FxTwitterApi.Post>(result.posts);
                replyCursor = result.replyCursor == null ? "" : result.replyCursor;
                transientScreen = "detail";
                renderDetail(result.post);
            } else if ("following".equals(result.mode)) {
                wizardOwner = result.profile.handle;
                selectionProfiles = result.following.profiles;
                renderFollowingSelection();
                if (result.following.nextCursor.length() > 0) {
                    showNotice("フォロー一覧の先頭100件を表示しています。", false);
                }
            } else if ("search_users".equals(result.mode)) {
                searchUserResults = result.users == null
                        ? new ArrayList<FxTwitterApi.Profile>() : result.users;
                localUserMatches = result.localHandles == null
                        ? new ArrayList<String>() : result.localHandles;
                if (TAB_SEARCH.equals(activeTab)) renderSearch();
            } else if ("search_posts".equals(result.mode)) {
                searchPostResults = result.posts == null
                        ? new ArrayList<FxTwitterApi.Post>() : result.posts;
                if (TAB_SEARCH.equals(activeTab)) renderSearch();
            } else if ("more_replies".equals(result.mode)) {
                if (result.posts != null) {
                    Set<String> existing = new HashSet<String>();
                    for (int i = 0; i < currentReplies.size(); i++) {
                        existing.add(currentReplies.get(i).id);
                    }
                    for (int i = 0; i < result.posts.size(); i++) {
                        if (existing.add(result.posts.get(i).id)) {
                            currentReplies.add(result.posts.get(i));
                        }
                    }
                }
                replyCursor = result.replyCursor;
                renderDetail(currentDetail);
            } else if ("monitor_add".equals(result.mode)) {
                addMonitoredAccount(result.profile.handle);
            }
            if (result.warning != null) {
                showNotice(result.warning, false);
            }
        }

        @Override
        protected void onCancelled() {
            if (activeTask != this) return;
            activeTask = null;
            progress.setVisibility(View.GONE);
            if ("home".equals(mode) && homePosts.size() > 0) {
                showNotice("更新を中止しました。表示中のフィードは保持しています。", false);
            }
        }
    }

    private void renderDetail(final FxTwitterApi.Post post) {
        transientScreen = "detail";
        clearNoticeNow();
        progress.setVisibility(View.GONE);
        headerBar.setVisibility(View.GONE);
        bottomTabs.setVisibility(View.GONE);
        screen.removeAllViews();
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        Button back = button("戻る");
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                transientScreen = "";
                showTab(activeTab);
            }
        });
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(68), dp(38)));
        toolbar.addView(sectionTitle("ツイート詳細"), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        screen.addView(toolbar, matchWrap());

        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(1), dp(5), dp(1), dp(10));
        addPostContent(content, post);
        if (post.quotedPost != null || post.quotedPostMessage.length() > 0) {
            content.addView(sectionTitle("引用元の投稿"), matchWrap());
            if (post.quotedPost != null) {
                addPostContent(content, post.quotedPost);
            } else {
                content.addView(emptyCard(post.quotedPostMessage), matchWrap());
            }
        }
        content.addView(sectionTitle("返信 (" + currentReplies.size() + ")"), matchWrap());
        if (currentReplies.size() == 0) {
            content.addView(emptyCard("返信は取得できませんでした、またはまだありません。"),
                    matchWrap());
        } else {
            renderPosts(content, currentReplies);
        }
        if (replyCursor.length() > 0) {
            Button moreReplies = button("さらに返信を読み込む");
            moreReplies.setOnClickListener(new View.OnClickListener() {
                public void onClick(View view) {
                    loadMoreReplies();
                }
            });
            content.addView(moreReplies, matchWrap());
        }
        TextView details = bodyTextRaw(detailText(post));
        details.setPadding(dp(10), dp(8), dp(10), dp(8));
        details.setBackgroundDrawable(cardBackground());
        LinearLayout.LayoutParams detailsParams = matchWrap();
        detailsParams.topMargin = dp(6);
        content.addView(details, detailsParams);

        final TextView raw = bodyText("");
        raw.setTextSize(11);
        raw.setPadding(dp(8), dp(8), dp(8), dp(8));
        raw.setBackgroundDrawable(cardBackground());
        raw.setVisibility(View.GONE);
        Button rawToggle = button("API全データを表示");
        rawToggle.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                if (raw.getVisibility() == View.VISIBLE) {
                    raw.setVisibility(View.GONE);
                    ((Button) view).setText(LegacyText.localize("API全データを表示"));
                } else {
                    raw.setText(post.detail == null ? "" : post.detail.toString());
                    raw.setVisibility(View.VISIBLE);
                    ((Button) view).setText(LegacyText.localize("API全データを閉じる"));
                }
            }
        });
        content.addView(rawToggle, matchWrap());
        content.addView(raw, matchWrap());
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        screen.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
    }

    private void renderImage(final String url) {
        imageReturnScreen = "detail".equals(transientScreen) ? "detail" : activeTab;
        transientScreen = "image";
        boolean immersive = "detail".equals(imageReturnScreen);
        headerBar.setVisibility(immersive ? View.GONE : View.VISIBLE);
        bottomTabs.setVisibility(immersive ? View.GONE : View.VISIBLE);
        screen.removeAllViews();
        LinearLayout toolbar = new LinearLayout(this);
        Button back = button("戻る");
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                if ("detail".equals(imageReturnScreen) && currentDetail != null) {
                    renderDetail(currentDetail);
                } else {
                    transientScreen = "";
                    showTab(activeTab);
                }
            }
        });
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(68), dp(38)));
        toolbar.addView(sectionTitle("画像"), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        screen.addView(toolbar, matchWrap());

        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setGravity(Gravity.CENTER);
        content.setOrientation(LinearLayout.VERTICAL);
        FrameLayout image = imageFrame(url, dp(300), dp(420));
        content.addView(image, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(420)));
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        screen.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));
    }

    private void renderPosts(LinearLayout parent, List<FxTwitterApi.Post> posts) {
        if (posts == null || posts.size() == 0) {
            parent.addView(emptyCard("表示できる公開投稿がありません。"), matchWrap());
            return;
        }
        List<FxTwitterApi.Post> ordered = new ArrayList<FxTwitterApi.Post>(posts);
        Collections.sort(ordered, new Comparator<FxTwitterApi.Post>() {
            public int compare(FxTwitterApi.Post left, FxTwitterApi.Post right) {
                if (popularSort) {
                    long leftScore = left.likes + left.reposts + left.replies;
                    long rightScore = right.likes + right.reposts + right.replies;
                    if (leftScore < rightScore) return 1;
                    if (leftScore > rightScore) return -1;
                }
                if (left.createdAt < right.createdAt) return 1;
                if (left.createdAt > right.createdAt) return -1;
                return 0;
            }
        });
        int count = Math.min(ordered.size(), MAX_VISIBLE_POSTS);
        for (int i = 0; i < count; i++) {
            addPostCard(parent, ordered.get(i));
        }
        if (ordered.size() > count) {
            parent.addView(bodyText("表示は先頭" + count + "件までです。"), matchWrap());
        }
    }

    private void addPostCard(LinearLayout parent, final FxTwitterApi.Post post) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(9), dp(8), dp(9), dp(8));
        card.setBackgroundDrawable(cardBackground());

        if (post.repostedByName.length() > 0 || post.repostedByHandle.length() > 0) {
            String label = post.repostedByName.length() > 0
                    ? post.repostedByName : "@" + post.repostedByHandle;
            TextView repost = bodyTextRaw(label
                    + LegacyText.localize("さんがリツイート"));
            repost.setTextColor(Color.rgb(85, 119, 89));
            repost.setTextSize(11);
            repost.setPadding(0, 0, 0, dp(5));
            if (post.repostedByHandle.length() > 0) {
                repost.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View view) {
                        loadProfile(post.repostedByHandle);
                    }
                });
            }
            card.addView(repost, matchWrap());
        }

        LinearLayout author = new LinearLayout(this);
        author.setGravity(Gravity.CENTER_VERTICAL);
        if (post.authorAvatarUrl.length() > 0) {
            FrameLayout avatar = imageFrame(post.authorAvatarUrl, dp(42), dp(42));
            author.addView(avatar, new LinearLayout.LayoutParams(dp(42), dp(42)));
        }
        TextView authorText = bodyText(post.authorName + "  @" + post.authorHandle);
        authorText.setTextColor(BLUE);
        authorText.setTypeface(Typeface.DEFAULT_BOLD);
        authorText.setPadding(dp(7), 0, 0, 0);
        author.addView(authorText, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        author.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                if (post.authorHandle.length() > 0) {
                    loadProfile(post.authorHandle, post);
                }
            }
        });
        card.addView(author, matchWrap());

        TextView body = bodyTextRaw(post.text);
        body.setTextSize(15);
        body.setPadding(0, dp(5), 0, dp(6));
        card.addView(body, matchWrap());

        if (post.photoUrls.size() > 0) {
            HorizontalScrollView mediaScroll = new HorizontalScrollView(this);
            mediaScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout mediaRow = new LinearLayout(this);
            FrameLayout image = imageFrame(post.photoUrls.get(0), dp(122), dp(132));
            LinearLayout.LayoutParams imageParams = new LinearLayout.LayoutParams(
                    dp(122), dp(132));
            imageParams.rightMargin = dp(4);
            mediaRow.addView(image, imageParams);
            mediaScroll.addView(mediaRow);
            card.addView(mediaScroll, matchWrap());
            if (post.photoUrls.size() > 1) {
                TextView more = bodyText("ほか" + (post.photoUrls.size() - 1)
                        + "枚は詳細画面で表示");
                more.setTextSize(11);
                card.addView(more, matchWrap());
            }
        }

        TextView meta = bodyText(formatTime(post.createdAt) + "    "
                + "いいね " + post.likes + "   RT " + post.reposts
                + "   返信 " + post.replies);
        meta.setTextSize(11);
        meta.setTextColor(Color.rgb(105, 101, 91));
        meta.setPadding(0, dp(5), 0, 0);
        card.addView(meta, matchWrap());
        addPostActions(card, post);
        card.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                loadDetail(post);
            }
        });
        LinearLayout.LayoutParams params = matchWrap();
        params.bottomMargin = dp(6);
        parent.addView(card, params);
    }

    private void addPostContent(LinearLayout parent, final FxTwitterApi.Post post) {
        if (post.repostedByName.length() > 0 || post.repostedByHandle.length() > 0) {
            String label = post.repostedByName.length() > 0
                    ? post.repostedByName : "@" + post.repostedByHandle;
            TextView repost = bodyTextRaw(label
                    + LegacyText.localize("さんがリツイート"));
            repost.setTextColor(Color.rgb(85, 119, 89));
            repost.setTextSize(12);
            repost.setPadding(dp(4), dp(3), dp(4), dp(4));
            if (post.repostedByHandle.length() > 0) {
                repost.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View view) {
                        loadProfile(post.repostedByHandle);
                    }
                });
            }
            parent.addView(repost, matchWrap());
        }
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(11), dp(10), dp(11), dp(10));
        card.setBackgroundDrawable(cardBackground());
        LinearLayout author = new LinearLayout(this);
        author.setGravity(Gravity.CENTER_VERTICAL);
        if (post.authorAvatarUrl.length() > 0) {
            author.addView(imageFrame(post.authorAvatarUrl, dp(54), dp(54)),
                    new LinearLayout.LayoutParams(dp(54), dp(54)));
        }
        TextView authorText = bodyText(post.authorName + "\n@" + post.authorHandle);
        authorText.setTextColor(BLUE);
        authorText.setTypeface(Typeface.DEFAULT_BOLD);
        authorText.setPadding(dp(8), 0, 0, 0);
        author.addView(authorText, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        author.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                if (post.authorHandle.length() > 0) {
                    loadProfile(post.authorHandle, post);
                }
            }
        });
        card.addView(author, matchWrap());
        TextView text = bodyTextRaw(post.text);
        text.setTextSize(17);
        text.setPadding(0, dp(12), 0, dp(10));
        card.addView(text, matchWrap());
        if (post.photoUrls.size() > 0) {
            for (int i = 0; i < post.photoUrls.size() && i < 4; i++) {
                LinearLayout.LayoutParams params = matchWrap();
                params.bottomMargin = dp(5);
                card.addView(imageFrame(post.photoUrls.get(i), dp(300), dp(260)), params);
            }
        }
        TextView meta = bodyText(formatTime(post.createdAt) + "\n"
                + "いいね " + post.likes + "   リポスト " + post.reposts
                + "   返信 " + post.replies);
        meta.setTextSize(12);
        meta.setPadding(0, dp(7), 0, 0);
        card.addView(meta, matchWrap());
        addPostActions(card, post);
        parent.addView(card, matchWrap());
    }

    private void addPostActions(LinearLayout parent, final FxTwitterApi.Post post) {
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER);
        actions.setPadding(0, dp(4), 0, 0);
        addPostAction(actions, "返信", new View.OnClickListener() {
            public void onClick(View view) {
                loadDetail(post);
            }
        });
        addPostAction(actions, "再共有", new View.OnClickListener() {
            public void onClick(View view) {
                sharePost(post);
            }
        });
        addPostAction(actions, isBookmarked(post.id) ? "保存済" : "保存",
                new View.OnClickListener() {
                    public void onClick(View view) {
                        toggleBookmark(post);
                    }
                });
        addPostAction(actions, "URLコピー", new View.OnClickListener() {
            public void onClick(View view) {
                copyPostLink(post);
            }
        });
        parent.addView(actions, matchWrap());
    }

    private void addPostAction(LinearLayout parent, String label,
            View.OnClickListener listener) {
        Button action = button(label);
        action.setTextSize(10);
        action.setMinHeight(dp(42));
        action.setOnClickListener(listener);
        parent.addView(action, new LinearLayout.LayoutParams(0, dp(46), 1.0f));
    }

    private void sharePost(FxTwitterApi.Post post) {
        String url = postUrl(post);
        String text = post.text.length() == 0 ? url : post.text + "\n" + url;
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_TEXT, text);
        try {
            startActivity(Intent.createChooser(share, "投稿を共有"));
        } catch (Exception exception) {
            showError("共有画面を開けませんでした: " + safeMessage(exception));
        }
    }

    private void copyPostLink(FxTwitterApi.Post post) {
        try {
            android.text.ClipboardManager clipboard =
                    (android.text.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            clipboard.setText(postUrl(post));
            showNotice("投稿リンクをコピーしました。", false);
        } catch (Exception exception) {
            showError("投稿リンクをコピーできませんでした: " + safeMessage(exception));
        }
    }

    private String postUrl(FxTwitterApi.Post post) {
        if (post.url.length() > 0) return post.url;
        if (post.authorHandle.length() > 0 && post.id.length() > 0) {
            return "https://x.com/" + post.authorHandle + "/status/" + post.id;
        }
        return "https://x.com/";
    }

    private boolean isBookmarked(String id) {
        return getSharedPreferences(PREFS, MODE_PRIVATE)
                .contains(BOOKMARK_PREFIX + id);
    }

    private void toggleBookmark(FxTwitterApi.Post post) {
        SharedPreferences.Editor editor =
                getSharedPreferences(PREFS, MODE_PRIVATE).edit();
        String key = BOOKMARK_PREFIX + post.id;
        boolean wasSaved = getSharedPreferences(PREFS, MODE_PRIVATE).contains(key);
        if (wasSaved) {
            editor.remove(key);
        } else {
            try {
                editor.putString(key, FxTwitterApi.encodePosts(
                        Collections.singletonList(post), 1));
            } catch (Exception exception) {
                showError("投稿を保存できませんでした: " + safeMessage(exception));
                return;
            }
        }
        if (!editor.commit()) {
            showError("保存状態を端末に記録できませんでした。");
            return;
        }
        showNotice(wasSaved ? "保存済み投稿から削除しました。"
                : "端末内に投稿を保存しました。", false);
        if (TAB_SEARCH.equals(activeTab)) renderSearch();
        else if (TAB_HOME.equals(activeTab)) renderHome();
    }

    private List<FxTwitterApi.Post> getBookmarkedPosts() {
        SharedPreferences preferences = getSharedPreferences(PREFS, MODE_PRIVATE);
        Map<String, ?> values = preferences.getAll();
        List<FxTwitterApi.Post> posts = new ArrayList<FxTwitterApi.Post>();
        List<String> invalidKeys = new ArrayList<String>();
        for (Map.Entry<String, ?> entry : values.entrySet()) {
            if (!entry.getKey().startsWith(BOOKMARK_PREFIX)
                    || !(entry.getValue() instanceof String)) continue;
            try {
                List<FxTwitterApi.Post> decoded = FxTwitterApi.decodePosts(
                        (String) entry.getValue());
                if (decoded.size() == 1) posts.add(decoded.get(0));
                else invalidKeys.add(entry.getKey());
            } catch (Exception exception) {
                invalidKeys.add(entry.getKey());
            }
        }
        Collections.sort(posts, new Comparator<FxTwitterApi.Post>() {
            public int compare(FxTwitterApi.Post left, FxTwitterApi.Post right) {
                if (left.createdAt < right.createdAt) return 1;
                if (left.createdAt > right.createdAt) return -1;
                return 0;
            }
        });
        if (invalidKeys.size() > 0) {
            SharedPreferences.Editor editor = preferences.edit();
            for (int i = 0; i < invalidKeys.size(); i++) {
                editor.remove(invalidKeys.get(i));
            }
            if (!editor.commit()) showError("破損した保存投稿を削除できませんでした。");
            else showNotice("読み込めない保存投稿を削除しました。", true);
        }
        return posts;
    }

    private LinearLayout profileCard(FxTwitterApi.Profile profile) {
        final String profileHandle = profile.handle;
        LinearLayout profileRoot = new LinearLayout(this);
        profileRoot.setOrientation(LinearLayout.VERTICAL);

        FrameLayout hero = new FrameLayout(this);
        hero.setBackgroundDrawable(gradient(
                new int[] {Color.rgb(68, 75, 82), Color.rgb(30, 35, 41)},
                Color.rgb(31, 35, 39), dp(2)));
        if (profile.bannerUrl.length() > 0) {
            FrameLayout banner = imageFrame(profile.bannerUrl,
                    getResources().getDisplayMetrics().widthPixels, dp(146), "");
            FrameLayout.LayoutParams bannerParams = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(146), Gravity.TOP);
            hero.addView(banner, bannerParams);
        }
        if (profile.avatarUrl.length() > 0) {
            FrameLayout avatar = imageFrame(profile.avatarUrl, dp(88), dp(88), "");
            FrameLayout.LayoutParams avatarParams = new FrameLayout.LayoutParams(
                    dp(94), dp(94), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            avatarParams.topMargin = dp(96);
            avatar.setPadding(dp(3), dp(3), dp(3), dp(3));
            avatar.setBackgroundDrawable(gradient(
                    new int[] {Color.WHITE, Color.rgb(236, 236, 236)},
                    Color.WHITE, dp(4)));
            hero.addView(avatar, avatarParams);
        }
        TextView name = bodyTextRaw(profile.name
                + (profile.verified ? LegacyText.localize("  認証済み") : ""));
        name.setTextColor(Color.WHITE);
        name.setTextSize(18);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams nameParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(30),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        nameParams.topMargin = dp(194);
        hero.addView(name, nameParams);
        TextView handle = bodyTextRaw("@" + profile.handle);
        handle.setTextColor(Color.rgb(225, 228, 231));
        handle.setTextSize(14);
        handle.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams handleParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(24),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        handleParams.topMargin = dp(222);
        hero.addView(handle, handleParams);
        profileRoot.addView(hero, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(252)));

        LinearLayout stats = new LinearLayout(this);
        stats.setGravity(Gravity.CENTER);
        stats.setBackgroundDrawable(cardBackground());
        addProfileStat(stats, formatCount(profile.statuses), "投稿");
        addProfileStat(stats, formatCount(profile.following), "フォロー");
        addProfileStat(stats, formatCount(profile.followers), "フォロワー");
        profileRoot.addView(stats, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(58)));

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        Button homeAction = button(isHomeSource(profile.handle)
                ? "ホーム表示先を編集" : "ホームに追加");
        homeAction.setTextColor(Color.WHITE);
        homeAction.setBackgroundDrawable(gradient(
                new int[] {Color.rgb(94, 183, 231), Color.rgb(37, 131, 197)},
                Color.rgb(28, 115, 181), dp(7)));
        homeAction.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                startWizard(TAB_ACCOUNT, profileHandle);
            }
        });
        actions.addView(homeAction, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42)));
        LinearLayout.LayoutParams actionParams = matchWrap();
        actionParams.topMargin = dp(5);
        profileRoot.addView(actions, actionParams);

        if (profile.description.length() > 0
                || profile.location.length() > 0 || profile.website.length() > 0) {
            LinearLayout bio = new LinearLayout(this);
            bio.setOrientation(LinearLayout.VERTICAL);
            bio.setPadding(dp(10), dp(8), dp(10), dp(8));
            bio.setBackgroundDrawable(cardBackground());
            if (profile.description.length() > 0) {
                bio.addView(bodyTextRaw(profile.description), matchWrap());
            }
            if (profile.location.length() > 0) {
                bio.addView(bodyTextRaw(LegacyText.localize("場所  ")
                        + profile.location), matchWrap());
            }
            if (profile.website.length() > 0) {
                bio.addView(bodyText("Web  " + profile.website), matchWrap());
            }
            LinearLayout.LayoutParams bioParams = matchWrap();
            bioParams.topMargin = dp(5);
            profileRoot.addView(bio, bioParams);
        }
        return profileRoot;
    }

    private void addProfileStat(LinearLayout parent, String value, String label) {
        LinearLayout stat = new LinearLayout(this);
        stat.setGravity(Gravity.CENTER);
        stat.setOrientation(LinearLayout.VERTICAL);
        TextView number = bodyText(value);
        number.setTypeface(Typeface.DEFAULT_BOLD);
        number.setTextSize(16);
        stat.addView(number, matchWrap());
        TextView title = bodyText(label);
        title.setTextColor(Color.rgb(132, 132, 132));
        title.setTextSize(11);
        stat.addView(title, matchWrap());
        parent.addView(stat, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1.0f));
    }

    private boolean isHomeSource(String handle) {
        List<String> sources = getSourceAccounts();
        for (int i = 0; i < sources.size(); i++) {
            if (sources.get(i).equalsIgnoreCase(handle)) return true;
        }
        return false;
    }

    private String formatCount(long count) {
        return NumberFormat.getIntegerInstance(Locale.getDefault()).format(count);
    }

    private void addUserCard(LinearLayout parent, final FxTwitterApi.Profile profile) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(7), dp(5), dp(7), dp(5));
        row.setBackgroundDrawable(cardBackground());
        if (profile.avatarUrl.length() > 0) {
            row.addView(imageFrame(profile.avatarUrl, dp(46), dp(46)),
                    new LinearLayout.LayoutParams(dp(46), dp(46)));
        }
        TextView text = bodyTextRaw(profile.name + "  @" + profile.handle
                + "\n" + profile.description);
        text.setTextSize(12);
        text.setPadding(dp(7), 0, 0, 0);
        row.addView(text, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                loadProfile(profile.handle);
            }
        });
        LinearLayout.LayoutParams params = matchWrap();
        params.bottomMargin = dp(5);
        parent.addView(row, params);
    }

    private void addLocalUserCard(LinearLayout parent, final String handle) {
        Button candidate = button("@" + handle + "  (登録フォロー先)");
        candidate.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        candidate.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                loadProfile(handle);
            }
        });
        LinearLayout.LayoutParams params = matchWrap();
        params.bottomMargin = dp(4);
        parent.addView(candidate, params);
    }

    private FrameLayout imageFrame(final String url, int width, int height) {
        return imageFrame(url, width, height, "画像を表示できません");
    }

    private FrameLayout imageFrame(final String url, int width, int height,
            String failureText) {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundDrawable(gradient(
                new int[] {Color.rgb(224, 219, 205), Color.rgb(206, 199, 183)},
                Color.rgb(184, 173, 148), dp(4)));
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        FrameLayout.LayoutParams imageParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        frame.addView(image, imageParams);
        TextView error = new TextView(this);
        error.setText(LegacyText.localize(failureText));
        error.setTextSize(10);
        error.setTextColor(INK);
        error.setGravity(Gravity.CENTER);
        error.setVisibility(View.GONE);
        frame.addView(error, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        imageLoader.load(url, image, error, width, height);
        frame.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                renderImage(url);
            }
        });
        return frame;
    }

    private TextView emptyCard(String text) {
        TextView card = bodyText(text);
        card.setGravity(Gravity.CENTER);
        card.setPadding(dp(14), dp(18), dp(14), dp(18));
        card.setBackgroundDrawable(cardBackground());
        return card;
    }

    private TextView sectionTitle(String text) {
        TextView title = new TextView(this);
        title.setText(LegacyText.localize(text));
        title.setTextColor(INK);
        title.setTextSize(16);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(dp(4), dp(4), dp(4), dp(5));
        return title;
    }

    private TextView bodyText(String text) {
        TextView label = new TextView(this);
        label.setText(LegacyText.localize(text == null ? "" : text));
        label.setTextColor(INK);
        label.setTextSize(14);
        return label;
    }

    private TextView bodyTextRaw(String text) {
        TextView label = new TextView(this);
        label.setText(text == null ? "" : text);
        label.setTextColor(INK);
        label.setTextSize(14);
        return label;
    }

    private Button button(String text) {
        Button button = new Button(this);
        button.setText(LegacyText.localize(text));
        button.setTextColor(INK);
        button.setTextSize(13);
        button.setPadding(dp(4), 0, dp(4), 0);
        button.setBackgroundDrawable(gradient(
                new int[] {Color.rgb(255, 253, 245), Color.rgb(221, 211, 188)},
                Color.rgb(159, 148, 125), dp(5)));
        return button;
    }

    private Button buttonRaw(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextColor(INK);
        button.setTextSize(13);
        button.setPadding(dp(4), 0, dp(4), 0);
        button.setBackgroundDrawable(gradient(
                new int[] {Color.rgb(255, 253, 245), Color.rgb(221, 211, 188)},
                Color.rgb(159, 148, 125), dp(5)));
        return button;
    }

    private GradientDrawable cardBackground() {
        return gradient(new int[] {Color.rgb(255, 253, 247), PAPER},
                Color.rgb(184, 173, 148), dp(5));
    }

    private GradientDrawable gradient(int[] colors, int stroke, int radius) {
        GradientDrawable drawable = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, colors);
        drawable.setCornerRadius(radius);
        drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private void showLoading(String message) {
        handler.removeCallbacks(clearNotice);
        notice.setText(LegacyText.localize(message));
        notice.setTextColor(INK);
        notice.setBackgroundDrawable(cardBackground());
        notice.setVisibility(View.VISIBLE);
        progress.setVisibility(View.VISIBLE);
    }

    private void showError(String message) {
        progress.setVisibility(View.GONE);
        showNotice("エラー: " + message, true);
    }

    private void showNotice(String message, boolean error) {
        setNotice(message, error);
        handler.removeCallbacks(clearNotice);
        handler.postDelayed(clearNotice, 5000);
    }

    private void setNotice(String message, boolean error) {
        notice.setText(LegacyText.localize(message));
        notice.setTextColor(error ? Color.rgb(135, 38, 35) : INK);
        notice.setBackgroundDrawable(error
                ? gradient(new int[] {Color.rgb(255, 235, 226), Color.rgb(249, 218, 203)},
                        Color.rgb(194, 109, 91), dp(4))
                : cardBackground());
        notice.setVisibility(View.VISIBLE);
    }

    private void clearNoticeNow() {
        handler.removeCallbacks(clearNotice);
        notice.setVisibility(View.GONE);
        notice.setText("");
    }

    private void showToast(String message) {
        Toast.makeText(this, LegacyText.localize(message), Toast.LENGTH_LONG).show();
    }

    private void scheduleAutoSync() {
        handler.removeCallbacks(autoSync);
        int minutes = getSyncInterval();
        if (resumed && minutes > 0) {
            handler.postDelayed(autoSync, minutes * 60L * 1000L);
        }
    }

    private int getSyncInterval() {
        return getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt(SYNC_INTERVAL_KEY, 0);
    }

    private void saveSyncInterval(int minutes) {
        SharedPreferences.Editor editor =
                getSharedPreferences(PREFS, MODE_PRIVATE).edit();
        editor.putInt(SYNC_INTERVAL_KEY, minutes);
        if (!editor.commit()) {
            showError("自動同期の設定を保存できませんでした。");
            return;
        }
        scheduleAutoSync();
        renderSettings();
        showNotice(minutes == 0 ? "自動同期をオフにしました。"
                : "アプリ起動中は" + minutes + "分ごとに同期します。", false);
    }

    private int getPostsPerFollowee() {
        return getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt(POSTS_PER_FOLLOWEE_KEY, 5);
    }

    private void saveIntegerSetting(String key, int value, String label) {
        SharedPreferences.Editor editor =
                getSharedPreferences(PREFS, MODE_PRIVATE).edit();
        editor.putInt(key, value);
        if (!editor.commit()) {
            showError(label + "を保存できませんでした。");
            return;
        }
        renderSettings();
    }

    private int getMonitorInterval() {
        return getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt(MONITOR_INTERVAL_KEY, 0);
    }

    private void saveMonitorInterval(int minutes) {
        SharedPreferences.Editor editor =
                getSharedPreferences(PREFS, MODE_PRIVATE).edit();
        editor.putInt(MONITOR_INTERVAL_KEY, minutes);
        if (!editor.commit()) {
            showError("通知間隔を保存できませんでした。");
            return;
        }
        PostMonitorScheduler.schedule(this);
        renderSettings();
        showNotice(minutes == 0 ? "投稿監視を停止しました。"
                : minutes + "分ごとの投稿監視を設定しました。", false);
    }

    private List<String> getMonitorAccounts() {
        String saved = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString(MONITORS_KEY, "");
        List<String> handles = new ArrayList<String>();
        String[] parts = saved.split(",");
        for (int i = 0; i < parts.length; i++) {
            String handle = normalizeHandle(parts[i]);
            boolean duplicate = false;
            for (int j = 0; j < handles.size(); j++) {
                if (handles.get(j).equalsIgnoreCase(handle)) {
                    duplicate = true;
                    break;
                }
            }
            if (handle.length() > 0 && !duplicate) {
                handles.add(handle);
            }
        }
        return handles;
    }

    private boolean isMonitoredAccount(String handle) {
        List<String> monitored = getMonitorAccounts();
        for (int i = 0; i < monitored.size(); i++) {
            if (monitored.get(i).equalsIgnoreCase(handle)) return true;
        }
        return false;
    }

    private List<FxTwitterApi.Post> loadCachedHomePosts() {
        String encoded = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString(HOME_CACHE_KEY, "");
        if (encoded.length() == 0) return new ArrayList<FxTwitterApi.Post>();
        try {
            List<FxTwitterApi.Post> cached = FxTwitterApi.decodePosts(encoded);
            if (cached.size() > MAX_VISIBLE_POSTS) {
                return new ArrayList<FxTwitterApi.Post>(
                        cached.subList(0, MAX_VISIBLE_POSTS));
            }
            return cached;
        } catch (Exception exception) {
            boolean removed = getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .remove(HOME_CACHE_KEY).commit();
            showNotice(removed
                    ? "保存済みフィードを読み込めなかったため、オンラインから更新します。"
                    : "保存済みフィードを読み込めず、破損キャッシュも削除できませんでした。", true);
            return new ArrayList<FxTwitterApi.Post>();
        }
    }

    private void saveHomeCache(List<FxTwitterApi.Post> posts) {
        List<FxTwitterApi.Post> recent = new ArrayList<FxTwitterApi.Post>(posts);
        Collections.sort(recent, new Comparator<FxTwitterApi.Post>() {
            public int compare(FxTwitterApi.Post left, FxTwitterApi.Post right) {
                if (left.createdAt < right.createdAt) return 1;
                if (left.createdAt > right.createdAt) return -1;
                return 0;
            }
        });
        try {
            String encoded = FxTwitterApi.encodePosts(recent, MAX_VISIBLE_POSTS);
            if (!getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString(HOME_CACHE_KEY, encoded).commit()) {
                showNotice("フィードは更新しましたが、端末への保存に失敗しました。", true);
            }
        } catch (Exception exception) {
            showNotice("フィードの保存に失敗しました: " + safeMessage(exception), true);
        }
    }

    private boolean saveMonitorAccounts(List<String> handles) {
        StringBuilder saved = new StringBuilder();
        for (int i = 0; i < handles.size(); i++) {
            String handle = normalizeHandle(handles.get(i));
            if (handle.length() == 0) continue;
            if (saved.length() > 0) saved.append(',');
            saved.append(handle);
        }
        return getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(MONITORS_KEY, saved.toString()).commit();
    }

    private void confirmRemoveSource(final String handle) {
        new AlertDialog.Builder(this)
                .setTitle(LegacyText.localize("ホームアカウントを削除"))
                .setMessage(LegacyText.localize(
                        "@" + handle + " と選択済みフォロー先を削除しますか？"))
                .setPositiveButton(LegacyText.localize("削除"),
                        new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        List<String> sources = getSourceAccounts();
                        sources.remove(handle);
                        SharedPreferences prefs =
                                getSharedPreferences(PREFS, MODE_PRIVATE);
                        boolean saved = saveSourceAccounts(sources)
                                && prefs.edit().remove(followingKey(handle)).commit();
                        if (!saved) {
                            showError("アカウント設定を削除できませんでした。");
                            return;
                        }
                        renderSettings();
                        if (sources.size() == 0) {
                            homePosts.clear();
                        }
                    }
                })
                .setNegativeButton(LegacyText.localize("キャンセル"), null)
                .show();
    }

    private List<String> getSourceAccounts() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String saved = prefs.getString(SOURCES_KEY, null);
        if (saved == null) {
            saved = prefs.getString(LEGACY_ACCOUNTS_KEY, "");
        }
        return splitHandles(saved);
    }

    private boolean saveSourceAccounts(List<String> accounts) {
        String saved = join(accounts, ",");
        SharedPreferences.Editor editor =
                getSharedPreferences(PREFS, MODE_PRIVATE).edit();
        editor.putString(SOURCES_KEY, saved);
        editor.putString(LEGACY_ACCOUNTS_KEY, saved);
        return editor.commit();
    }

    private List<String> getSelectedFollowing(String owner) {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String key = followingKey(owner);
        if (!prefs.contains(key)) return null;
        return splitHandles(prefs.getString(key, ""));
    }

    private boolean hasFollowingSelection(String owner) {
        return getSharedPreferences(PREFS, MODE_PRIVATE).contains(followingKey(owner));
    }

    private boolean saveSelectedFollowing(String owner, List<String> handles) {
        SharedPreferences.Editor editor =
                getSharedPreferences(PREFS, MODE_PRIVATE).edit();
        editor.putString(followingKey(owner), join(handles, ","));
        return editor.commit();
    }

    private String followingKey(String owner) {
        return FOLLOWING_PREFIX + owner.toLowerCase(Locale.US);
    }

    private String getFollowingCountText(String owner) {
        List<String> selected = getSelectedFollowing(owner);
        return selected == null ? "未設定" : String.valueOf(selected.size()) + "件";
    }

    private List<String> splitHandles(String value) {
        List<String> handles = new ArrayList<String>();
        if (value == null || value.length() == 0) return handles;
        String[] parts = value.split(",");
        for (int i = 0; i < parts.length; i++) {
            String handle = normalizeHandle(parts[i]);
            if (handle.length() > 0 && !handles.contains(handle)) {
                handles.add(handle);
            }
        }
        return handles;
    }

    private List<String> profileHandles(List<FxTwitterApi.Profile> profiles) {
        List<String> handles = new ArrayList<String>();
        for (int i = 0; i < profiles.size(); i++) {
            handles.add(profiles.get(i).handle);
        }
        return handles;
    }

    private List<String> findLocalHandles(String query) {
        String needle = query.toLowerCase(Locale.US).replace("@", "");
        LinkedHashSet<String> all = new LinkedHashSet<String>();
        List<String> sources = getSourceAccounts();
        for (int i = 0; i < sources.size(); i++) {
            all.add(sources.get(i));
            List<String> selected = getSelectedFollowing(sources.get(i));
            if (selected != null) all.addAll(selected);
        }
        List<String> result = new ArrayList<String>();
        for (String handle : all) {
            if (handle.toLowerCase(Locale.US).contains(needle)) {
                result.add(handle);
            }
        }
        return result;
    }

    private List<FxTwitterApi.Post> findLocalPosts(
            List<FxTwitterApi.Post> source, String query) {
        String needle = query.toLowerCase(Locale.US);
        List<FxTwitterApi.Post> matches = new ArrayList<FxTwitterApi.Post>();
        for (int i = 0; i < source.size(); i++) {
            FxTwitterApi.Post post = source.get(i);
            if (post.text.toLowerCase(Locale.US).contains(needle)
                    || post.authorHandle.toLowerCase(Locale.US).contains(needle)
                    || post.authorName.toLowerCase(Locale.US).contains(needle)) {
                matches.add(post);
            }
        }
        return matches;
    }

    private String normalizeHandle(String value) {
        String handle = value == null ? "" : value.trim();
        while (handle.startsWith("@")) handle = handle.substring(1);
        return handle.matches("[A-Za-z0-9_]{1,15}") ? handle : "";
    }

    private String formatTime(long timestamp) {
        if (timestamp <= 0) return "";
        Date date = new Date(timestamp * 1000L);
        return new SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(date);
    }

    private String safeMessage(Exception exception) {
        String message = exception.getMessage();
        if (exception instanceof FxTwitterApi.ApiException) {
            int status = ((FxTwitterApi.ApiException) exception).statusCode;
            if (status == 429) {
                return "FxTwitter APIの一時的な呼び出し制限です。少し待って再試行してください。";
            }
            if (status >= 500) {
                return "FxTwitter APIが一時的に利用できません (HTTP "
                        + status + ")。少し待って再試行してください。";
            }
        }
        if (message == null || message.length() == 0) {
            return "通信または応答の読み取りに失敗しました。";
        }
        String normalized = message.toLowerCase(Locale.US);
        if (normalized.contains("user is not found")
                || normalized.contains("user not found")) {
            return "FxTwitterで公開プロフィールが見つかりません。"
                    + "ユーザー名の変更・削除、またはAPI側の一時的な不整合が考えられます。";
        }
        if (normalized.contains("un reserved")
                || normalized.contains("unreserved")) {
            return "FxTwitter APIが一時的に利用できない応答を返しました。少し待って再試行してください。";
        }
        return message;
    }

    private String join(List<String> values, String separator) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) result.append(separator);
            result.append(values.get(i));
        }
        return result.toString();
    }

    private String detailText(FxTwitterApi.Post post) {
        JSONObject value = post.detail;
        if (value == null) return post.text;
        StringBuilder text = new StringBuilder();
        appendField(text, "本文", value, "text");
        appendField(text, "投稿ID", value, "id");
        appendField(text, "URL", value, "url");
        appendField(text, "日時", value, "created_at");
        appendField(text, "言語", value, "lang");
        appendField(text, "ソース", value, "source");
        appendField(text, "センシティブ", value, "possibly_sensitive");
        appendField(text, "いいね", value, "likes");
        appendField(text, "リポスト", value, "reposts");
        appendField(text, "返信", value, "replies");
        appendField(text, "引用", value, "quotes");
        appendField(text, "表示回数", value, "views");
        appendField(text, "ブックマーク", value, "bookmarks");

        JSONObject author = value.optJSONObject("author");
        if (author != null) {
            text.append(LegacyText.localize("\n[投稿者]\n"));
            appendField(text, "名前", author, "name");
            appendField(text, "ID", author, "id");
            appendField(text, "アカウント", author, "screen_name");
            appendField(text, "紹介", author, "description");
            appendField(text, "場所", author, "location");
            appendField(text, "開始日", author, "joined");
            appendField(text, "フォロワー", author, "followers");
            appendField(text, "フォロー", author, "following");
            appendField(text, "投稿数", author, "statuses");
            appendField(text, "プロフィール画像", author, "avatar_url");
            appendField(text, "ヘッダー画像", author, "banner_url");
        }
        JSONObject replyingTo = value.optJSONObject("replying_to");
        if (replyingTo != null) {
            text.append(LegacyText.localize("\n[返信先]\n"));
            appendField(text, "ID", replyingTo, "id");
            appendField(text, "アカウント", replyingTo, "screen_name");
            appendField(text, "URL", replyingTo, "url");
        }
        JSONObject media = value.optJSONObject("media");
        appendMedia(text, media == null ? null : media.optJSONArray("photos"), "写真");
        appendMedia(text, media == null ? null : media.optJSONArray("videos"), "動画");
        JSONObject poll = value.optJSONObject("poll");
        if (poll != null) {
            text.append(LegacyText.localize("\n[投票]\n"));
            appendField(text, "総投票数", poll, "total_votes");
            appendField(text, "終了日時", poll, "ends_at");
            JSONArray choices = poll.optJSONArray("choices");
            if (choices != null) {
                for (int i = 0; i < choices.length(); i++) {
                    JSONObject choice = choices.optJSONObject(i);
                    if (choice != null) {
                        appendField(text, "選択肢", choice, "label");
                        appendField(text, "票数", choice, "count");
                        appendField(text, "割合", choice, "percentage");
                    }
                }
            }
        }
        JSONObject quote = value.optJSONObject("quote");
        if (quote != null) {
            text.append(LegacyText.localize("\n[引用投稿]\n"));
            appendField(text, "ID", quote, "id");
            appendField(text, "本文", quote, "text");
            JSONObject quoteAuthor = quote.optJSONObject("author");
            if (quoteAuthor != null) {
                appendField(text, "投稿者", quoteAuthor, "screen_name");
                appendField(text, "表示名", quoteAuthor, "name");
            }
        }
        return text.toString();
    }

    private void appendField(StringBuilder output, String label,
            JSONObject object, String key) {
        if (object == null || !object.has(key) || object.isNull(key)) return;
        Object value = object.opt(key);
        if (value == null || value == JSONObject.NULL) return;
        output.append(LegacyText.localize(label))
                .append(": ").append(value.toString()).append('\n');
    }

    private void appendMedia(StringBuilder output, JSONArray media, String title) {
        if (media == null || media.length() == 0) return;
        output.append('\n').append('[')
                .append(LegacyText.localize(title)).append("]\n");
        for (int i = 0; i < media.length(); i++) {
            JSONObject item = media.optJSONObject(i);
            if (item == null) continue;
            appendField(output, "URL", item, "url");
            appendField(output, "代替テキスト", item, "altText");
            appendField(output, "幅", item, "width");
            appendField(output, "高さ", item, "height");
            appendField(output, "長さ(秒)", item, "duration");
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private static final class LoadResult {
        String mode;
        String error;
        String warning;
        boolean automatic;
        FxTwitterApi.Profile profile;
        FxTwitterApi.FollowingPage following;
        FxTwitterApi.Post post;
        FxTwitterApi.Conversation conversation;
        String replyCursor;
        List<FxTwitterApi.Post> posts;
        List<FxTwitterApi.Profile> users;
        List<String> localHandles;
    }

    private static final class TimelineFetchResult {
        String handle;
        String error;
        List<FxTwitterApi.Post> posts;
    }
}
