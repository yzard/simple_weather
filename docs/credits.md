# Sources and credits · 数据和素材来源

## Weather and maps · 气象与地图

- [Open-Meteo](https://open-meteo.com/en/docs) provides forecasts and geocoding. The app also uses [air quality forecasts](https://open-meteo.com/en/docs/air-quality-api) based on CAMS and [historical reanalysis](https://open-meteo.com/en/docs/historical-weather-api) for climate comparisons. [Terms](https://open-meteo.com/en/terms)
- [RainViewer](https://www.rainviewer.com/api.html) provides radar imagery. The app estimates precipitation motion locally. The 60 chart points can also represent 15-minute model averages. These are estimates, and radar coverage varies.
- [WMO Severe Weather Information Centre](https://severeweather.wmo.int/note.html) aggregates participating authorities’ warnings. Check the issuing agency for the original bulletin.
- [OpenFreeMap](https://openfreemap.org/) · [OpenMapTiles](https://openmaptiles.org/) · © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright). The app renders vector tiles and can fall back to raster tiles. [Ventusky](https://www.ventusky.com/) opens externally with the selected map center.
- [commons-suncalc](https://github.com/shred/commons-suncalc) supports astronomical calculations.

天气、空气质量和历史气候使用 Open-Meteo 数据。雷达图来自 RainViewer，分钟降水由客户端估算。气象预警来自 WMO 汇集的各地公告，覆盖范围和更新频率随地区变化。地图底图采用 OpenFreeMap、OpenMapTiles 和 OpenStreetMap。打开 Ventusky 会向外部服务传递地图中心坐标。请在使用或部署前查阅各数据源的使用条件。

## Sky and Moon · 天空与月面

- [Overcast clouds](https://www.pexels.com/video/time-lapse-of-moving-clouds-in-sky-12145215/), [cumulus](https://www.pexels.com/video/blue-sky-and-clouds-time-lapse-10452770/) and [blue sky](https://www.pexels.com/video/time-lapse-video-of-sky-clouds-5354480/) via [Pexels](https://www.pexels.com/license/). Cropped, graded and interpolated into portrait loops with weather effects.
- [The Milky Way panorama](https://www.eso.org/public/images/eso0932a/) by **ESO/S. Brunier**, [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Rotated, cropped, color graded and composited with highlights and clouds.
- [NASA / Clementine, PIA00302](https://science.nasa.gov/photojournal/nearside-of-earths-moon-as-seen-by-the-clementine-spacecraft/) supplies the lunar texture. The app shades it using the estimated phase.

天空视频由实拍素材裁切、调色、插帧并加入天气效果，输出规格为 2160 × 3840、60 帧每秒。实际播放取决于设备解码能力。星空经过旋转裁切、调色及云层合成，仅作背景。月相按日期计算明暗分界。
