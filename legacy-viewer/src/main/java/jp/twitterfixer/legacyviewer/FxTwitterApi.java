package jp.twitterfixer.legacyviewer;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

final class FxTwitterApi {
    private static final String BASE = "https://api.fxtwitter.com/2";
    private static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    private static final int MAX_CACHED_TIMELINES = 120;
    private static final int MAX_CACHED_CONVERSATIONS = 3;
    private final Context appContext;
    private final Map<String, CachedPosts> postsCache =
            new HashMap<String, CachedPosts>();
    private final Map<String, CachedConversation> conversationCache =
            new HashMap<String, CachedConversation>();

    FxTwitterApi(Context context) {
        appContext = context.getApplicationContext();
    }

    static final class Profile {
        final String id;
        final String handle;
        final String name;
        final String description;
        final String avatarUrl;
        final String bannerUrl;
        final String location;
        final String website;
        final String joined;
        final boolean protectedAccount;
        final boolean verified;
        final long followers;
        final long following;
        final long statuses;

        Profile(JSONObject value) {
            id = value.optString("id", "");
            handle = normalizeAtPrefix(value.optString("screen_name", ""));
            name = value.optString("name", handle);
            description = value.optString("description", "");
            avatarUrl = value.optString("avatar_url", "");
            bannerUrl = value.optString("banner_url", "");
            location = value.optString("location", "");
            JSONObject site = value.optJSONObject("website");
            website = site == null ? "" : site.optString("url", "");
            joined = value.optString("joined", "");
            protectedAccount = value.optBoolean("protected", false);
            JSONObject verification = value.optJSONObject("verification");
            verified = verification != null && verification.optBoolean("verified", false);
            followers = value.optLong("followers", 0);
            following = value.optLong("following", 0);
            statuses = value.optLong("statuses", 0);
        }

        Profile(String handle, String name, String avatarUrl) {
            id = "";
            this.handle = normalizeAtPrefix(handle);
            this.name = name == null || name.length() == 0 ? this.handle : name;
            description = "";
            this.avatarUrl = avatarUrl == null ? "" : avatarUrl;
            bannerUrl = "";
            location = "";
            website = "";
            joined = "";
            protectedAccount = false;
            verified = false;
            followers = 0;
            following = 0;
            statuses = 0;
        }
    }

    static final class FollowingPage {
        final List<Profile> profiles;
        final String nextCursor;

        FollowingPage(List<Profile> profiles, String nextCursor) {
            this.profiles = profiles;
            this.nextCursor = nextCursor;
        }
    }

    static final class Conversation {
        final Post status;
        final List<Post> thread;
        final List<Post> replies;
        final String nextCursor;

        Conversation(Post status, List<Post> thread, List<Post> replies, String nextCursor) {
            this.status = status;
            this.thread = thread;
            this.replies = replies;
            this.nextCursor = nextCursor;
        }
    }

    static final class Post {
        final String id;
        final String text;
        final String url;
        final String authorName;
        final String authorHandle;
        final long createdAt;
        final long likes;
        final long reposts;
        final long replies;
        final List<String> photoUrls;
        final String authorAvatarUrl;
        final String replyingToHandle;
        final String repostedByName;
        final String repostedByHandle;
        final Post quotedPost;
        final String quotedPostMessage;
        final JSONObject detail;

        Post(JSONObject value) {
            this(value, false, 0);
        }

        Post(JSONObject value, boolean includeDetail) {
            this(value, includeDetail, 0);
        }

        private Post(JSONObject value, boolean includeDetail, int quoteDepth) {
            id = value.optString("id", "");
            text = value.optString("text", "");
            url = value.optString("url", "");
            createdAt = value.optLong("created_timestamp", 0);
            likes = value.optLong("likes", 0);
            reposts = value.optLong("reposts", 0);
            replies = value.optLong("replies", 0);
            JSONObject author = value.optJSONObject("author");
            authorName = author == null ? "" : author.optString("name", "");
            authorHandle = normalizeAtPrefix(
                    author == null ? "" : author.optString("screen_name", ""));
            authorAvatarUrl = author == null ? "" : author.optString("avatar_url", "");
            JSONObject replyingTo = value.optJSONObject("replying_to");
            replyingToHandle = normalizeAtPrefix(replyingTo == null
                    ? "" : replyingTo.optString("screen_name", ""));
            JSONObject repostedBy = value.optJSONObject("reposted_by");
            repostedByName = repostedBy == null ? "" : repostedBy.optString("name", "");
            repostedByHandle = normalizeAtPrefix(repostedBy == null
                    ? "" : repostedBy.optString("screen_name", ""));
            JSONObject quote = value.optJSONObject("quote");
            if (quote == null) {
                quotedPost = null;
                quotedPostMessage = "";
            } else if ("tombstone".equals(quote.optString("type"))) {
                quotedPost = null;
                String reason = quote.optString("message", "");
                quotedPostMessage = reason.length() == 0
                        ? quote.optString("reason", "引用元の投稿は表示できません。")
                        : reason;
            } else if (quoteDepth < 1 && !"tombstone".equals(
                    quote.optString("type"))) {
                quotedPost = new Post(quote, includeDetail, quoteDepth + 1);
                quotedPostMessage = "";
            } else {
                quotedPost = null;
                quotedPostMessage = "引用元の投稿を読み込めませんでした。";
            }
            photoUrls = new ArrayList<String>();
            JSONObject media = value.optJSONObject("media");
            JSONArray photos = media == null ? null : media.optJSONArray("photos");
            if (photos != null) {
                for (int i = 0; i < photos.length(); i++) {
                    JSONObject photo = photos.optJSONObject(i);
                    String photoUrl = photo == null ? "" : photo.optString("url", "");
                    if (photoUrl.length() > 0) {
                        photoUrls.add(photoUrl);
                    }

                }
            }
            detail = includeDetail ? value : null;
        }
    }

    Profile getProfile(String handle) throws Exception {
        JSONObject response = get("/profile/" + encodeHandle(handle));
        JSONObject value = response.optJSONObject("user");
        if (value == null) {
            throw new ApiException(message(response, "プロフィールが見つかりません。"));
        }
        Profile profile = new Profile(value);
        if (profile.handle.length() == 0) {
            throw new ApiException(message(response, "プロフィール名を読み取れませんでした。"));
        }
        return profile;
    }

    List<Post> getPosts(String handle) throws Exception {
        return getPosts(handle, 20);
    }

    List<Post> getPosts(String handle, int count) throws Exception {
        return getPosts(handle, count, false);
    }

    List<Post> getPosts(String handle, int count, boolean bypassCache) throws Exception {
        if (count < 1 || count > 100) {
            throw new ApiException("投稿取得件数は1〜100で指定してください。");
        }
        String encodedHandle = encodeHandle(handle);
        String cacheKey = encodedHandle.toLowerCase(Locale.US) + ":" + count;
        List<Post> cached = bypassCache ? null : getCachedPosts(cacheKey);
        if (cached != null) {
            return cached;
        }
        JSONObject response = get("/profile/" + encodedHandle
                + "/statuses?count=" + count);
        JSONArray rows = response.optJSONArray("results");
        if (rows == null) {
            throw new ApiException(message(response, "投稿一覧を読み取れませんでした。"));
        }
        List<Post> result = new ArrayList<Post>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) {
                continue;
            }
            if ("status".equals(row.optString("type"))) {
                Post post = new Post(row);
                if (post.id.length() > 0) {
                    result.add(post);
                }
            }
        }
        putCachedPosts(cacheKey, result);
        return result;
    }

    FollowingPage getFollowing(String handle, String cursor) throws Exception {
        String path = "/profile/" + encodeHandle(handle) + "/following?count=100";
        if (cursor != null && cursor.length() > 0) {
            path += "&cursor=" + URLEncoder.encode(cursor, "UTF-8");
        }
        JSONObject response = get(path);
        JSONArray rows = response.optJSONArray("results");
        if (rows == null) {
            throw new ApiException(message(response, "フォロー一覧を読み取れませんでした。"));
        }
        List<Profile> profiles = new ArrayList<Profile>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row != null && row.optString("screen_name", "").length() > 0) {
                profiles.add(new Profile(row));
            }
        }
        JSONObject pageCursor = response.optJSONObject("cursor");
        String next = pageCursor == null ? "" : pageCursor.optString("bottom", "");
        return new FollowingPage(profiles, next);
    }

    List<Profile> searchUsers(String query, int count) throws Exception {
        String normalized = validateSearchQuery(query);
        JSONObject response = get("/search/users?q=" + URLEncoder.encode(normalized, "UTF-8")
                + "&count=" + count);
        JSONArray rows = response.optJSONArray("results");
        if (rows == null) {
            throw new ApiException(message(response, "ユーザー検索結果を読み取れませんでした。"));
        }
        List<Profile> result = new ArrayList<Profile>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row != null && "profile".equals(row.optString("type"))) {
                result.add(new Profile(row));
            }
        }
        return result;
    }

    List<Post> searchPosts(String query, int count) throws Exception {
        String normalized = validateSearchQuery(query);
        JSONObject response = get("/search?q=" + URLEncoder.encode(normalized, "UTF-8")
                + "&feed=latest&count=" + count);
        JSONArray rows = response.optJSONArray("results");
        if (rows == null) {
            throw new ApiException(message(response, "投稿検索結果を読み取れませんでした。"));
        }
        List<Post> result = new ArrayList<Post>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row != null && "status".equals(row.optString("type"))) {
                result.add(new Post(row, true));
            }
        }
        return result;
    }

    Post getPost(String id) throws Exception {
        validatePostId(id);
        JSONObject response = get("/status/" + id);
        JSONObject value = response.optJSONObject("status");
        if (value == null || !"status".equals(value.optString("type"))) {
            throw new ApiException(message(response, "投稿を取得できませんでした。"));
        }
        return new Post(value, true);
    }

    Conversation getConversation(String id, String cursor) throws Exception {
        validatePostId(id);
        String normalizedCursor = cursor == null ? "" : cursor;
        String cacheKey = id + ":" + normalizedCursor;
        Conversation cached = getCachedConversation(cacheKey);
        if (cached != null) return cached;

        String path = "/conversation/" + id + "?ranking_mode=likes";
        if (normalizedCursor.length() > 0) {
            path += "&cursor=" + URLEncoder.encode(normalizedCursor, "UTF-8");
        }
        JSONObject response = get(path);
        JSONObject statusValue = response.optJSONObject("status");
        if (statusValue == null || !"status".equals(statusValue.optString("type"))) {
            throw new ApiException(message(response, "投稿の返信を読み込めませんでした。"));
        }
        List<Post> thread = parsePosts(response.optJSONArray("thread"));
        List<Post> replies = parsePosts(response.optJSONArray("replies"));
        JSONObject cursorObject = response.optJSONObject("cursor");
        String nextCursor = cursorObject == null
                ? "" : cursorObject.optString("bottom", "");
        Conversation result = new Conversation(
                new Post(statusValue, true), thread, replies, nextCursor);
        putCachedConversation(cacheKey, result);
        return result;
    }

    private List<Post> parsePosts(JSONArray rows) {
        List<Post> result = new ArrayList<Post>();
        if (rows == null) return result;
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row != null && "status".equals(row.optString("type"))) {
                result.add(new Post(row, true));
            }
        }
        return result;
    }

    private void validatePostId(String id) throws ApiException {
        if (id == null || !id.matches("[0-9]{2,20}")) {
            throw new ApiException("投稿IDの形式が正しくありません。");
        }
    }

    private List<Post> getCachedPosts(String key) {
        long ttl = cacheTtlMillis();
        if (ttl <= 0) return null;
        synchronized (postsCache) {
            CachedPosts cached = postsCache.get(key);
            if (cached == null || System.currentTimeMillis() - cached.createdAt > ttl) {
                return null;
            }
            return new ArrayList<Post>(cached.posts);
        }
    }

    private void putCachedPosts(String key, List<Post> posts) {
        synchronized (postsCache) {
            if (!postsCache.containsKey(key)
                    && postsCache.size() >= MAX_CACHED_TIMELINES) {
                postsCache.remove(postsCache.keySet().iterator().next());
            }
            postsCache.put(key, new CachedPosts(System.currentTimeMillis(),
                    new ArrayList<Post>(posts)));
        }
    }

    private Conversation getCachedConversation(String key) {
        long ttl = cacheTtlMillis();
        if (ttl <= 0) return null;
        synchronized (conversationCache) {
            CachedConversation cached = conversationCache.get(key);
            return cached == null || System.currentTimeMillis() - cached.createdAt > ttl
                    ? null : cached.conversation;
        }
    }

    private void putCachedConversation(String key, Conversation conversation) {
        synchronized (conversationCache) {
            if (!conversationCache.containsKey(key)
                    && conversationCache.size() >= MAX_CACHED_CONVERSATIONS) {
                conversationCache.remove(conversationCache.keySet().iterator().next());
            }
            conversationCache.put(key, new CachedConversation(
                    System.currentTimeMillis(), conversation));
        }
    }

    private long cacheTtlMillis() {
        SharedPreferences preferences =
                appContext.getSharedPreferences("retrofeed", Context.MODE_PRIVATE);
        int minutes = preferences.getInt("api_cache_minutes", 5);
        return minutes * 60L * 1000L;
    }

    private JSONObject get(String path) throws Exception {
        Exception lastFailure = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                return getOnce(path);
            } catch (ApiException exception) {
                lastFailure = exception;
                if (attempt > 0 || !shouldRetry(path, exception.statusCode)) {
                    throw exception;
                }
            } catch (IOException exception) {
                lastFailure = exception;
                if (attempt > 0) throw exception;
            }
            try {
                TimeUnit.MILLISECONDS.sleep(400L);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw exception;
            }
        }
        throw lastFailure == null
                ? new ApiException("FxTwitterへの接続に失敗しました。") : lastFailure;
    }

    private JSONObject getOnce(String path) throws Exception {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(BASE + path);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(20000);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "RetroFeed/0.1 (Android)");

            int status = connection.getResponseCode();
            ApiUsage.record(appContext, path);
            if (status == HttpURLConnection.HTTP_NO_CONTENT) {
                return new JSONObject("{\"code\":204,\"results\":[]}");
            }
            InputStream stream = status >= 400
                    ? connection.getErrorStream()
                    : connection.getInputStream();
            if (stream == null) {
                throw new ApiException("FxTwitterから応答本文がありません (HTTP "
                        + status + ")。", status);
            }
            String body = readBody(stream);
            JSONObject response;
            try {
                response = new JSONObject(body);
            } catch (org.json.JSONException exception) {
                throw new ApiException("FxTwitterの応答を解析できません (HTTP "
                        + status + ")。", status);
            }
            int apiCode = response.optInt("code", status);
            if (status < 200 || status >= 300 || apiCode < 200 || apiCode >= 300) {
                int failureCode = status < 200 || status >= 300 ? status : apiCode;
                throw new ApiException(message(response,
                        "FxTwitter APIエラー") + " (HTTP " + status + ")", failureCode);
            }
            return response;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static boolean shouldRetry(String path, int statusCode) {
        if (statusCode == 408 || statusCode == 429
                || statusCode == 500 || statusCode == 502 || statusCode == 504) {
            return true;
        }
        return statusCode == 503 && !path.contains("/search");
    }

    static String encodePosts(List<Post> posts, int limit) throws Exception {
        JSONArray rows = new JSONArray();
        int count = Math.min(posts.size(), limit);
        for (int i = 0; i < count; i++) {
            Post post = posts.get(i);
            JSONObject row = new JSONObject();
            row.put("id", post.id);
            row.put("text", post.text);
            row.put("url", post.url);
            row.put("created_timestamp", post.createdAt);
            row.put("likes", post.likes);
            row.put("reposts", post.reposts);
            row.put("replies", post.replies);
            JSONObject author = new JSONObject();
            author.put("name", post.authorName);
            author.put("screen_name", post.authorHandle);
            author.put("avatar_url", post.authorAvatarUrl);
            row.put("author", author);
            if (post.replyingToHandle.length() > 0) {
                JSONObject replyingTo = new JSONObject();
                replyingTo.put("screen_name", post.replyingToHandle);
                row.put("replying_to", replyingTo);
            }
            if (post.repostedByName.length() > 0
                    || post.repostedByHandle.length() > 0) {
                JSONObject repostedBy = new JSONObject();
                repostedBy.put("name", post.repostedByName);
                repostedBy.put("screen_name", post.repostedByHandle);
                row.put("reposted_by", repostedBy);
            }
            if (post.quotedPost != null) {
                row.put("quote", postToJson(post.quotedPost));
            } else if (post.quotedPostMessage.length() > 0) {
                JSONObject tombstone = new JSONObject();
                tombstone.put("type", "tombstone");
                tombstone.put("message", post.quotedPostMessage);
                row.put("quote", tombstone);
            }
            JSONArray photos = new JSONArray();
            for (int j = 0; j < post.photoUrls.size(); j++) {
                JSONObject photo = new JSONObject();
                photo.put("url", post.photoUrls.get(j));
                photos.put(photo);
            }
            JSONObject media = new JSONObject();
            media.put("photos", photos);
            row.put("media", media);
            rows.put(row);
        }
        return rows.toString();
    }

    private static JSONObject postToJson(Post post) throws Exception {
        JSONArray encoded = new JSONArray(encodePosts(
                java.util.Collections.singletonList(post), 1));
        return encoded.getJSONObject(0);
    }

    static List<Post> decodePosts(String json) throws Exception {
        JSONArray rows = new JSONArray(json);
        List<Post> posts = new ArrayList<Post>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row != null && row.optString("id", "").length() > 0) {
                posts.add(new Post(row));
            }
        }
        return posts;
    }

    private static final class CachedPosts {
        final long createdAt;
        final List<Post> posts;

        CachedPosts(long createdAt, List<Post> posts) {
            this.createdAt = createdAt;
            this.posts = posts;
        }
    }

    private static final class CachedConversation {
        final long createdAt;
        final Conversation conversation;

        CachedConversation(long createdAt, Conversation conversation) {
            this.createdAt = createdAt;
            this.conversation = conversation;
        }
    }

    private static String readBody(InputStream stream) throws Exception {
        if (stream == null) {
            throw new ApiException("サーバーから応答本文がありません。");
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int total = 0;
        int count;
        try {
            while ((count = stream.read(buffer)) != -1) {
                total += count;
                if (total > MAX_RESPONSE_BYTES) {
                    throw new ApiException("応答が大きすぎるため読み込みを中止しました。");
                }
                output.write(buffer, 0, count);
            }
        } finally {
            stream.close();
        }
        return new String(output.toByteArray(), "UTF-8");
    }

    private static String encodeHandle(String handle) throws Exception {
        String normalized = normalizeAtPrefix(handle);
        if (!normalized.matches("[A-Za-z0-9_]{1,15}")) {
            throw new ApiException("アカウント名は英数字と_で入力してください。");
        }
        return URLEncoder.encode(normalized, "UTF-8");
    }

    private static String normalizeAtPrefix(String handle) {
        String normalized = handle == null ? "" : handle.trim();
        while (normalized.startsWith("@")) {
            normalized = normalized.substring(1);
        }
        return normalized;
    }

    private static String validateSearchQuery(String query) throws ApiException {
        String normalized = query == null ? "" : query.trim();
        if (normalized.length() < 1 || normalized.length() > 512) {
            throw new ApiException("検索語は1〜512文字で入力してください。");
        }
        return normalized;
    }

    private static String message(JSONObject response, String fallback) {
        String value = response.optString("message", "");
        if (value.length() == 0) {
            JSONObject error = response.optJSONObject("error");
            value = error == null ? response.optString("error", "")
                    : error.optString("message", "");
        }
        if (value.length() == 0) {
            value = response.optString("reason", "");
        }
        return value.length() == 0 ? fallback : value;
    }

    static final class ApiException extends Exception {
        final int statusCode;

        ApiException(String message) {
            this(message, -1);
        }

        ApiException(String message, int statusCode) {
            super(message);
            this.statusCode = statusCode;
        }
    }
}
