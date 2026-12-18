# Sources and credits · 数据和素材来源

## Weather and maps · 气象与地图

- [WMO World Weather Information Service](https://worldweather.wmo.int) publishes national meteorological services’ daily forecasts. [Data guide](https://worldweather.wmo.int/en/dataguide.html). Automatic selection requires a matching country and a forecast station within approximately 25 km. The nearby-city browser offers up to three alternatives within 150 km.
- [MET Norway Locationforecast](https://api.met.no/weatherapi/locationforecast/2.0/documentation) is used under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). The app converts wind units and weather symbols, calculates local times, and estimates daily ranges from available samples. [Usage policy](https://api.met.no/doc/TermsOfService)
- [US National Weather Service](https://www.weather.gov/documentation/services-web-api) supplements SWIC with point-based active warnings. The device checks this source directly. The optional relay continues to watch SWIC and RainViewer.
- [Open-Meteo](https://open-meteo.com/en/docs) provides forecasts and geocoding. The app also uses [air quality forecasts](https://open-meteo.com/en/docs/air-quality-api) based on CAMS and [historical reanalysis](https://open-meteo.com/en/docs/historical-weather-api) for climate comparisons. [Terms](https://open-meteo.com/en/terms)
- [RainViewer](https://www.rainviewer.com/api.html) provides radar imagery. The app estimates precipitation motion locally. The 60 chart points can also represent 15-minute model averages. These are estimates, and radar coverage varies.
- [WMO Severe Weather Information Centre](https://severeweather.wmo.int/note.html) aggregates participating authorities’ warnings. Check the issuing agency for the original bulletin.
- [OpenFreeMap](https://openfreemap.org/) · [OpenMapTiles](https://openmaptiles.org/) · © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright). The app renders vector tiles and can fall back to raster tiles. [Ventusky](https://www.ventusky.com/) opens externally with the selected map center.
- [commons-suncalc](https://github.com/shred/commons-suncalc) supports astronomical calculations.

当地每日预报来自世界气象组织世界天气信息服务和发布机构。其他预报由 Open-Meteo 或挪威气象局提供。空气质量和历史气候使用 Open-Meteo 数据。雷达图来自 RainViewer，分钟降水由客户端估算。气象预警来自 WMO 汇集的各地公告，覆盖范围和更新频率随地区变化。地图底图采用 OpenFreeMap、OpenMapTiles 和 OpenStreetMap。打开 Ventusky 会向外部服务传递地图中心坐标。请在使用或部署前查阅各数据源的使用条件。

## Sky and Moon · 天空与月面

- [Overcast clouds](https://www.pexels.com/video/time-lapse-of-moving-clouds-in-sky-12145215/), [cumulus](https://www.pexels.com/video/blue-sky-and-clouds-time-lapse-10452770/) and [blue sky](https://www.pexels.com/video/time-lapse-video-of-sky-clouds-5354480/) via [Pexels](https://www.pexels.com/license/). Cropped, graded and interpolated into portrait loops with weather effects.
- [Lightning in the Clouds](https://www.pexels.com/video/lightning-in-the-clouds-5116864/) by Viktoria B. via [Pexels](https://www.pexels.com/license/). The strong storm loop combines cropped cloud illumination from the 4K 30 fps footage with the existing rain and branching lightning. The composite is 60 fps. No sound or Apple footage is included.
- [The Milky Way panorama](https://www.eso.org/public/images/eso0932a/) by **ESO/S. Brunier**, [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Rotated, cropped, color graded and composited with highlights and clouds.
- [NASA / Clementine, PIA00302](https://science.nasa.gov/photojournal/nearside-of-earths-moon-as-seen-by-the-clementine-spacecraft/) supplies the lunar texture. The app shades it using the estimated phase.

天空视频由实拍素材裁切、调色、插帧并加入天气效果，输出规格为 2160 × 3840、60 帧每秒。实际播放取决于设备解码能力。星空经过旋转裁切、调色及云层合成，仅作背景。月相按日期计算明暗分界。

## Request accounting · 请求计量

[Open-Meteo pricing](https://open-meteo.com/en/pricing) lists non-commercial limits of 600 per minute, 5,000 per hour, 10,000 per day and 300,000 per month. This app estimates weighted use from the number of points, fields and days and rounds up. It splits 30-year archive requests into decades. The minute, hour and day windows roll. The month is UTC. These estimates cannot include other clients sharing an IP.

[RainViewer](https://www.rainviewer.com/api/transition-faq.html) is capped locally at 100 requests per minute. MET Norway requires fewer than 20 requests per second across the entire application, so the local ceiling is 19. The local limits for WWIS, SWIC and NWS are respectively 2, 8 and 2 requests per second. These three are app choices. A server 429 triggers backoff, honoring Retry-After when available. An installation cannot guarantee a shared quota across different devices or relay processes.

每台设备独立记录各来源用量和限流冷却时间。共享网络上的其他应用、其他设备和中继服务可能共同消耗上游额度。常规地点更新次数和供应商计费单位分别计算。后台任务可能受 Android 省电策略延迟。
