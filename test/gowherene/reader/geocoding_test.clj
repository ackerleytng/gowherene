(ns gowherene.reader.geocoding-test
  (:require [clojure.test :refer [deftest is testing]]
            [clojure.data.json :as json]
            [clj-http.client :as client]
            [gowherene.reader.geocoding :as geocoding]))

(def ^:private sample-search-body
  (json/write-str {:found 1
                   :results [{:LATITUDE "1.3007" :LONGITUDE "103.8395"}]}))

(deftest token-caching-and-expiry-test
  (testing "caches fetched token and refreshes only when within expiry buffer"
    (let [now-atom (atom 10000)
          post-calls (atom 0)
          get-tokens (atom [])]
      (reset! @#'geocoding/token-cache nil)
      (with-redefs [geocoding/onemap-credentials (constantly {:email "a@b.com" :password "pw"})
                    geocoding/now-seconds (fn [] @now-atom)
                    client/post (fn [_ _]
                                  (let [n (swap! post-calls inc)]
                                    {:status 200
                                     :body (json/write-str
                                            {:access_token (str "tok-" n)
                                             :expiry_timestamp (str (+ @now-atom 10000))})}))
                    client/get (fn [_ opts]
                                 (swap! get-tokens conj (get-in opts [:headers "Authorization"]))
                                 {:status 200 :body sample-search-body})]
        ;; First call fetches token
        (is (= {:lat (Float/parseFloat "1.3007") :lng (Float/parseFloat "103.8395")}
               (geocoding/geocode-onemap "238896")))
        (is (= 1 @post-calls))
        ;; Second call well before expiry reuses cached token
        (swap! now-atom + 1000)
        (is (some? (geocoding/geocode-onemap "238896")))
        (is (= 1 @post-calls))
        ;; Advancing into the 1-hour refresh buffer triggers renewal
        (swap! now-atom + 6000)
        (is (some? (geocoding/geocode-onemap "238896")))
        (is (= 2 @post-calls))
        (is (= ["tok-1" "tok-1" "tok-2"] @get-tokens))))))

(deftest token-401-retry-test
  (testing "invalidates token and retries once on 401"
    (let [post-calls (atom 0)
          get-calls (atom 0)]
      (reset! @#'geocoding/token-cache {:token "stale-tok" :expires-at 9999999999})
      (with-redefs [geocoding/onemap-credentials (constantly {:email "a@b.com" :password "pw"})
                    geocoding/now-seconds (constantly 10000)
                    client/post (fn [_ _]
                                  (swap! post-calls inc)
                                  {:status 200
                                   :body (json/write-str {:access_token "fresh-tok"
                                                          :expiry_timestamp "9999999999"})})
                    client/get (fn [_ opts]
                                 (swap! get-calls inc)
                                 (if (= "fresh-tok" (get-in opts [:headers "Authorization"]))
                                   {:status 200 :body sample-search-body}
                                   {:status 401 :body "{\"message\":\"Unauthorized\"}"}))]
        (is (= {:lat (Float/parseFloat "1.3007") :lng (Float/parseFloat "103.8395")}
               (geocoding/geocode-onemap "238896")))
        (is (= 1 @post-calls))
        (is (= 2 @get-calls))))))

(deftest missing-credentials-test
  (testing "returns nil when email/password are not configured"
    (reset! @#'geocoding/token-cache nil)
    (with-redefs [geocoding/onemap-credentials (constantly nil)
                  client/get (fn [_ _]
                               {:status 401 :body "{\"message\":\"Unauthorized\"}"})]
      (is (nil? (geocoding/geocode-onemap "238896"))))))
