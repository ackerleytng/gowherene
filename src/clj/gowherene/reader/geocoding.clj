(ns gowherene.reader.geocoding
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [clj-http.client :as client]
            [environ.core :refer [env]]
            [clojure.data.json :as json]))

(def ^:private onemap-token-url
  "https://www.onemap.gov.sg/api/auth/post/getToken")

(def ^:private onemap-search-url
  "https://www.onemap.gov.sg/api/common/elastic/search")

(def ^:private refresh-buffer-seconds
  "Refresh the cached token 1 hour before its 72-hour expiry."
  3600)

(defonce ^:private token-cache (atom nil))
(defonce ^:private token-lock (Object.))

(defn- now-seconds []
  (quot (System/currentTimeMillis) 1000))

(defn- read-secret
  [secrets-file env-key]
  (or
   ;; Look for the secrets file first (deployment)
   (and (.exists (io/file secrets-file)) (str/trim (slurp secrets-file)))
   ;; Otherwise use environment variable / .lein-env
   (env env-key)))

(defn- onemap-credentials []
  (let [email (read-secret "/run/secrets/onemap-email" :onemap-email)
        password (read-secret "/run/secrets/onemap-password" :onemap-password)]
    (when (and (not (str/blank? email)) (not (str/blank? password)))
      {:email email :password password})))

(defn- parse-expiry [raw]
  (cond
    (number? raw) (long raw)
    (string? raw) (Long/parseLong raw)
    :else nil))

(defn- fetch-onemap-token
  [{:keys [email password]}]
  (let [{:keys [status body]}
        (client/post onemap-token-url
                     {:throw-exceptions false
                      :content-type :json
                      :body (json/write-str {:email email :password password})})]
    (if (= 200 status)
      (let [{:keys [access_token expiry_timestamp]} (json/read-str body :key-fn keyword)
            expires-at (parse-expiry expiry_timestamp)]
        (if (and access_token expires-at)
          (do
            (log/info "Fetched new OneMap API token, expires at" expires-at)
            {:token access_token :expires-at expires-at})
          (do
            (log/error "OneMap getToken response missing access_token or expiry_timestamp:" body)
            nil)))
      (do
        (log/error "OneMap getToken returned" status ":" body)
        nil))))

(defn- token-valid?
  [{:keys [token expires-at]} now]
  (boolean (and token expires-at (< now (- expires-at refresh-buffer-seconds)))))

(defn- invalidate-token!
  [failed-token]
  (swap! token-cache (fn [cached]
                       (if (= (:token cached) failed-token)
                         nil
                         cached))))

(defn- get-onemap-token
  []
  (if-let [creds (onemap-credentials)]
    (let [now (now-seconds)
          cached @token-cache]
      (if (token-valid? cached now)
        (:token cached)
        (locking token-lock
          (let [now' (now-seconds)
                cached' @token-cache]
            (if (token-valid? cached' now')
              (:token cached')
              (when-let [fresh (fetch-onemap-token creds)]
                (reset! token-cache fresh)
                (:token fresh)))))))
    (do
      (log/error "OneMap credentials not configured (:onemap-email / :onemap-password)")
      nil)))

(defn- do-geocode-request
  [address token]
  (let [opts (cond-> {:throw-exceptions false
                      :query-params {:searchVal address
                                     :returnGeom "Y"
                                     :getAddrDetails "Y"}}
               token (assoc :headers {"Authorization" token}))]
    (client/get onemap-search-url opts)))

(defn- raw-geocode-onemap
  [address]
  (let [token (get-onemap-token)
        {:keys [status body]} (do-geocode-request address token)
        {:keys [status body]} (if (and (= 401 status) (onemap-credentials))
                                (do
                                  (log/warn "OneMap returned 401; refreshing token and retrying")
                                  (invalidate-token! token)
                                  (if-let [new-token (get-onemap-token)]
                                    (do-geocode-request address new-token)
                                    {:status status :body body}))
                                {:status status :body body})]
    (if (not= 200 status)
      {:error (str "OneMap geocoding returned " status " for '" address "': " body) :data nil}
      {:error nil :data (json/read-str body :key-fn keyword)})))

(defn geocode-onemap
  [address]
  (let [{error :error
         {:keys [found results]} :data} (raw-geocode-onemap address)]
    (when error
      (log/error error))
    (when (and found (pos? found))
      (let [result (get results 0)]
        {:lat (Float/parseFloat (:LATITUDE result))
         :lng (Float/parseFloat (:LONGITUDE result))}))))

(defn render-location
  [{:keys [postal-code road-name building-number]}]
  (str/join
   " "
   [(or building-number "")
    (or road-name "")
    (or postal-code "")]))

(defn geocode
  [search-key]
  (geocode-onemap search-key))

(defn add-latlng
  [{:keys [type value location] :as input}]
  (if-let [search-key
           (case type
             :postal-code value
             :labelled (render-location location)
             nil)]
    (assoc input :latlng (geocode search-key))
    input))
