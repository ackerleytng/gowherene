(ns frontend.components.recommendation-map
  (:require [clojure.set :as set]
            [clojure.string :as str]
            [re-frame.core :as re-frame]
            [frontend.subs :as subs]
            [frontend.utils.scrolling :refer [scroll-to-id]]
            [frontend.utils.color :refer [build-color]]
            ["maplibre-gl" :as maplibregl]
            [react]))

(def liberty-style-url
  "https://tiles.openfreemap.org/styles/liberty")

(def custom-attributions
  #js ["<a href=\"https://maplibre.org/\" target=\"_blank\" rel=\"noopener noreferrer\">MapLibre</a>"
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

(defn render-map [el]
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

(defn add-color [url recommendations]
  (let [color (build-color url)]
    (map #(assoc % :color color) recommendations)))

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
  "Given results, add color for each of the results"
  [results]
  (->> results
       (map (fn [[k v]] (->> v
                             (add-color k)
                             (add-offset-to-recommendations k))))
       (apply concat)))

(defn recommendation-map []
  (let [results @(re-frame/subscribe [::subs/results])
        recommendations (build-recommendations results)]
    [:div.container.is-widescreen.space-out-top
     [:f> the-map {:recommendations recommendations}]]))
