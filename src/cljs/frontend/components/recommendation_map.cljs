(ns frontend.components.recommendation-map
  (:require [clojure.set :as set]
            [clojure.string :as str]
            [re-frame.core :as re-frame]
            [frontend.subs :as subs]
            [frontend.utils.scrolling :refer [scroll-to-id]]
            ["maplibre-gl" :as maplibregl]
            ["react" :as react]))

(def liberty-style-url
  "https://tiles.openfreemap.org/styles/liberty")

(def sg-mrt-data-url
  "data/sg-mrt.geojson")

(def custom-attributions
  #js ["<a href=\"https://maplibre.org/\" target=\"_blank\" rel=\"noopener noreferrer\">MapLibre</a>"
       "MRT lines via <a href=\"https://github.com/cheeaun/sgraildata\" target=\"_blank\" rel=\"noopener noreferrer\">SG Rail Data</a>"
       "Geocoding via <a href=\"https://www.onemap.gov.sg/\" target=\"_blank\" rel=\"noopener noreferrer\">OneMap</a> &copy; <a href=\"https://www.sla.gov.sg/\" target=\"_blank\" rel=\"noopener noreferrer\">Singapore Land Authority</a>"])

(def singapore-bounds
  #js [#js [103.640231 1.236344]
       #js [104.036779 1.471183]])

(def singapore-max-bounds
  #js [#js [103.55 1.13]
       #js [104.12 1.50]])

(defn render-location
  [{:keys [postal-code unit-number road-name building-number]}]
  (str/join
   " "
   [(or building-number "")
    (or road-name "")
    (or unit-number "")
    (if postal-code (str "S(" postal-code ")") "")]))

(defn marker-el [color label label-num]
  (let [el (.createElement js/document "div")]
    (set! (.-className el) "recommendation-map-marker")
    (when label
      (set! (.-title el) label))
    (set! (.-innerHTML el)
          (str "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"32\" height=\"32\" viewBox=\"0 0 32 32\" fill=\"none\">"
               "<path fill=\"" color "\" d=\"M16 0c-5.523 0-10 4.477-10 10 0 10 10 22 10 22s10-12 10-22c0-5.523-4.477-10-10-10z\"/>"
               "<circle fill=\"#fff\" cx=\"16\" cy=\"10\" r=\"3\"/>"
               "<text x=\"16\" y=\"10\" font-family=\"Arial, sans-serif\" font-size=\"8\" fill=\"#333\" text-anchor=\"middle\" dominant-baseline=\"middle\">"
               (or label-num "")
               "</text>"
               "</svg>"))
    el))

(defn popup-el [title content]
  (let [container (.createElement js/document "div")
        heading   (.createElement js/document "h4")
        body      (.createElement js/document "div")]
    (set! (.-textContent heading) (or title ""))
    (set! (.-textContent body) (or content ""))
    (.appendChild container heading)
    (.appendChild container body)
    container))

(defn marker
  [{:keys [latlng label location color]}]
  (let [{:keys [lat lng]} latlng
        label-num (when label (second (re-find #"^\s*(\d+)" label)))
        el        (marker-el color label label-num)
        ^js p     (doto ^js (maplibregl/Popup. #js {:offset 25})
                    (.setDOMContent (popup-el label (render-location location))))]
    (doto ^js (maplibregl/Marker. #js {:element el
                                       :anchor "bottom"})
      (.setLngLat #js [lng lat])
      (.setPopup p))))

(defn update-map
  [^js ml-map pairs-ref recommendations]
  (let [pairs               (.-current pairs-ref)
        existing-recs-set   (set (keys pairs))
        recommendations-set (set recommendations)
        to-add              (set/difference recommendations-set existing-recs-set)
        to-remove           (set/difference existing-recs-set recommendations-set)]
    (doseq [r to-remove]
      (.remove ^js (get pairs r))
      (set! (.-current pairs-ref) (dissoc (.-current pairs-ref) r)))
    (doseq [r to-add]
      (let [^js m (marker r)]
        (.addTo m ml-map)
        (set! (.-current pairs-ref) (assoc (.-current pairs-ref) r m))))
    (let [coords (keep (fn [{:keys [latlng]}]
                         (when-let [{:keys [lat lng]} latlng]
                           #js [lng lat]))
                       (keys (.-current pairs-ref)))]
      (cond
        (seq coords)
        (let [^js bounds (reduce (fn [^js b coord] (.extend b coord))
                                 (maplibregl/LngLatBounds.)
                                 coords)]
          (.fitBounds ml-map bounds #js {:padding 48 :maxZoom 16}))

        (seq to-remove)
        (.fitBounds ml-map singapore-bounds #js {:padding 24})))))

(defn first-symbol-layer-id [^js ml-map]
  (when-let [^js style (.getStyle ml-map)]
    (when-let [layers (.-layers style)]
      (some (fn [^js layer]
              (when (= "symbol" (.-type layer))
                (.-id layer)))
            (array-seq layers)))))

(defn add-mrt-layers! [^js ml-map]
  (let [before-id (first-symbol-layer-id ml-map)]
    (.addSource ml-map "sg-mrt" (clj->js {:type "geojson"
                                          :data sg-mrt-data-url}))
    (doseq [layer
            [{:id "sg-lrt-lines-casing"
              :type "line"
              :source "sg-mrt"
              :minzoom 11.5
              :filter ["all"
                       ["==" ["get" "kind"] "line"]
                       ["==" ["get" "network"] "singapore-lrt"]]
              :layout {:line-cap "round"
                       :line-join "round"}
              :paint {:line-color "#ffffff"
                      :line-opacity 0.8
                      :line-width ["interpolate" ["linear"] ["zoom"]
                                   11.5 2
                                   14 3.2
                                   17 4.5]}}
             {:id "sg-lrt-lines"
              :type "line"
              :source "sg-mrt"
              :minzoom 11.5
              :filter ["all"
                       ["==" ["get" "kind"] "line"]
                       ["==" ["get" "network"] "singapore-lrt"]]
              :layout {:line-cap "round"
                       :line-join "round"}
              :paint {:line-color ["get" "color"]
                      :line-opacity 0.75
                      :line-width ["interpolate" ["linear"] ["zoom"]
                                   11.5 1.2
                                   14 2
                                   17 3]}}
             {:id "sg-mrt-lines-casing"
              :type "line"
              :source "sg-mrt"
              :filter ["all"
                       ["==" ["get" "kind"] "line"]
                       ["==" ["get" "network"] "singapore-mrt"]]
              :layout {:line-cap "round"
                       :line-join "round"}
              :paint {:line-color "#ffffff"
                      :line-opacity 0.85
                      :line-width ["interpolate" ["linear"] ["zoom"]
                                   10 2.6
                                   12 4.2
                                   15 6.2
                                   18 7.6]}}
             {:id "sg-mrt-lines"
              :type "line"
              :source "sg-mrt"
              :filter ["all"
                       ["==" ["get" "kind"] "line"]
                       ["==" ["get" "network"] "singapore-mrt"]]
              :layout {:line-cap "round"
                       :line-join "round"}
              :paint {:line-color ["get" "color"]
                      :line-opacity 0.85
                      :line-width ["interpolate" ["linear"] ["zoom"]
                                   10 1.6
                                   12 2.6
                                   15 4.2
                                   18 5.5]}}
             {:id "sg-lrt-stations"
              :type "circle"
              :source "sg-mrt"
              :minzoom 12.5
              :filter ["all"
                       ["==" ["get" "kind"] "station"]
                       ["==" ["get" "network"] "singapore-lrt"]]
              :paint {:circle-color "#ffffff"
                      :circle-stroke-color ["get" "color"]
                      :circle-radius ["interpolate" ["linear"] ["zoom"]
                                      12.5 1.8
                                      15 3]
                      :circle-stroke-width 1.2}}
             {:id "sg-mrt-stations"
              :type "circle"
              :source "sg-mrt"
              :minzoom 11
              :filter ["all"
                       ["==" ["get" "kind"] "station"]
                       ["==" ["get" "network"] "singapore-mrt"]]
              :paint {:circle-color "#ffffff"
                      :circle-stroke-color ["get" "color"]
                      :circle-radius ["interpolate" ["linear"] ["zoom"]
                                      11 ["case" ["get" "interchange"] 2.6 1.8]
                                      13 ["case" ["get" "interchange"] 4.2 3]
                                      16 ["case" ["get" "interchange"] 5.5 4.5]]
                      :circle-stroke-width ["interpolate" ["linear"] ["zoom"]
                                            11 1.2
                                            13 1.8
                                            16 2.2]}}]]
      (.addLayer ml-map (clj->js layer) before-id))))

(defn render-map [el]
  (maplibregl/setWorkerUrl "maplibre-gl-worker.mjs")
  (let [^js ml-map (maplibregl/Map.
                    #js {:container el
                         :style liberty-style-url
                         :bounds singapore-bounds
                         :fitBoundsOptions #js {:padding 24}
                         :minZoom 9.5
                         :maxZoom 19
                         :maxBounds singapore-max-bounds
                         :cooperativeGestures true
                         :attributionControl #js {:customAttribution custom-attributions}})]
    (.addControl ml-map
                 (maplibregl/NavigationControl. #js {:showCompass false})
                 "top-left")
    (.on ml-map "load" #(add-mrt-layers! ml-map))
    ml-map))

(defn the-map [{:keys [recommendations]}]
  (let [map-el-ref (react/useRef nil)
        map-ref    (react/useRef nil)
        pairs-ref  (react/useRef {})]
    (react/useEffect
     (fn []
       (when-let [el (.-current map-el-ref)]
         (set! (.-current map-ref) (render-map el)))
       (fn []
         (when-let [^js m (.-current map-ref)]
           (.remove m)
           (set! (.-current map-ref) nil)
           (set! (.-current pairs-ref) {}))))
     #js [])
    (react/useEffect
     (fn []
       (when-let [m (.-current map-ref)]
         (update-map m pairs-ref recommendations)
         (when (seq recommendations)
           (scroll-to-id "recommendation-map")))
       js/undefined)
     #js [recommendations])
    [:div#recommendation-map {:ref map-el-ref :style #js {:height "100vh"}}]))

(defn add-color [color recommendations]
  (map #(assoc % :color color) recommendations))

(defn add-offset [latlng url]
  (let [offset (/ (mod (hash url) 250) 1000000)
        {:keys [lat lng]} latlng]
    {:lat (+ lat offset) :lng (+ lng offset)}))

(defn add-offset-to-recommendations
  "Add random offset to lat and lng, to try to make completely overlapping
  markers slightly distinct"
  [url recommendations]
  (map #(update % :latlng add-offset url) recommendations))

(defn build-recommendations
  "Given results and url->color map, add color for each of the results"
  [results url-colors]
  (->> results
       (map (fn [[k v]] (->> v
                             (add-color (get url-colors k))
                             (add-offset-to-recommendations k))))
       (apply concat)))

(defn recommendation-map []
  (let [results @(re-frame/subscribe [::subs/results])
        url-colors @(re-frame/subscribe [::subs/url-colors])
        recommendations (build-recommendations results url-colors)]
    [:div.container.is-widescreen.space-out-top
     [:f> the-map {:recommendations recommendations}]]))
