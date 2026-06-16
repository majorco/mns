package me.bytebeats.mns.tool

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.ui.awt.RelativePoint
import com.intellij.ui.tabs.TabInfo
import com.intellij.ui.tabs.impl.JBTabsImpl
import me.bytebeats.mns.enumation.FundChartType
import me.bytebeats.mns.enumation.StockChartType
import me.bytebeats.mns.network.HttpClientPool
import me.bytebeats.mns.ui.swing.KLineCandle
import me.bytebeats.mns.ui.swing.KLineChartPanel
import me.bytebeats.mns.ui.swing.MinuteLineChartPanel
import me.bytebeats.mns.ui.swing.MinuteLinePoint
import java.awt.Dimension
import java.awt.Point
import java.net.MalformedURLException
import java.net.URL
import javax.swing.ImageIcon
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.SwingConstants

object PopupsUtil {
    private const val TENCENT_K_LINE_URL = "https://web.ifzq.gtimg.cn/appstock/app/fqkline/get?param=%s,%s,,,%d,qfq"
    private const val TENCENT_MINUTE_URL = "https://web.ifzq.gtimg.cn/appstock/app/minute/query?code=%s"
    private const val TENCENT_US_MINUTE_URL = "https://web.ifzq.gtimg.cn/appstock/app/UsMinute/query?code=%s"
    private const val K_LINE_LIMIT = 120

    /**
     * pop up k-line chart of funds
     */
    fun popFundChart(code: String, chartType: FundChartType, anchor: Point) {
        if (ProjectManager.getInstance().defaultProject.isDisposed) {
            return
        }
        if (chartType != FundChartType.EstimatedNetWorth) {
            NotificationUtil.infoBalloon("To be implemented!")
            return
        }
        val netWorthTabInfo = try {
            TabInfo(
                JLabel(
                    ImageIcon(
                        URL(
                            StringResUtils.URL_FUND_CHART_ESTIMATED_NET_WORTH.format(
                                code,
                                System.currentTimeMillis()
                            )
                        )
                    )
                )
            )
        } catch (ignore: MalformedURLException) {
            NotificationUtil.info(ignore.message)
            return
        }
        netWorthTabInfo.setText(chartType.description)
        val tabs = JBTabsImpl(ProjectManager.getInstance().defaultProject)
        tabs.addTab(netWorthTabInfo)
        JBPopupFactory.getInstance()
            .createComponentPopupBuilder(tabs, null)
            .setMovable(true)
            .setRequestFocus(true)
            .createPopup()
            .show(RelativePoint.fromScreen(anchor))
    }

    /**
     * stock chart url
     */
    private fun stockChartUrl(stockSymbol: String, chartType: StockChartType): String {
        val normalizedStockSymbol = stockSymbol.removePrefix("s_")
        val market = normalizedStockSymbol.take(2)
        val symbol = normalizedStockSymbol.substring(2)
        return when (market) {
            "sh", "sz" -> {
                StringResUtils.URL_SINA_CHART_CN_FORMATTER.format(
                    StringResUtils.URL_SINA_CHART,
                    chartType.type,
                    normalizedStockSymbol,
                    System.currentTimeMillis()
                )
            }
            "us" -> {
                if (chartType == StockChartType.Minute) {
                    StringResUtils.URL_SINA_CHART_MIN_FORMATTER.format(
                        StringResUtils.URL_SINA_CHART,
                        chartType.type,
                        market,
                        symbol,
                        System.currentTimeMillis()
                    )
                } else {
                    StringResUtils.URL_SINA_CHART_US_FORMATTER.format(
                        StringResUtils.URL_SINA_CHART,
                        market,
                        chartType.type,
                        symbol.lowercase(),
                        System.currentTimeMillis()
                    )
                }
            }
            "hk" -> {
                if (chartType == StockChartType.Minute) {
                    StringResUtils.URL_SINA_CHART_MIN_FORMATTER.format(
                        StringResUtils.URL_SINA_CHART,
                        chartType.type,
                        market,
                        symbol,
                        System.currentTimeMillis()
                    )
                } else {
                    StringResUtils.URL_SINA_CHART_HK_FORMATTER.format(
                        StringResUtils.URL_SINA_CHART,
                        market,
                        chartType.type,
                        symbol,
                        System.currentTimeMillis()
                    )
                }
            }
            else -> ""
        }
    }

    private fun normalizedStockSymbol(stockSymbol: String): String {
        return stockSymbol.removePrefix("s_")
    }

    private fun tencentKLineSymbol(stockSymbol: String): String {
        val normalizedStockSymbol = normalizedStockSymbol(stockSymbol)
        if (!normalizedStockSymbol.startsWith("us")) {
            return normalizedStockSymbol
        }
        val quote = HttpClientPool.getInstance().get(StringResUtils.QT_STOCK_URL + normalizedStockSymbol)
        val fullCode = Regex("(?<=v_${Regex.escape(normalizedStockSymbol)}=\").*?(?=\";)").find(quote)
            ?.value
            ?.split("~")
            ?.getOrNull(2)
        return if (fullCode.isNullOrBlank()) normalizedStockSymbol else "us$fullCode"
    }

    private fun kLinePeriod(chartType: StockChartType): String {
        return when (chartType) {
            StockChartType.Weekly -> "week"
            StockChartType.Monthly -> "month"
            else -> "day"
        }
    }

    private fun parseKLineArray(stockData: JsonObject, chartType: StockChartType): JsonArray? {
        val period = kLinePeriod(chartType)
        return stockData.getAsJsonArray("qfq$period") ?: stockData.getAsJsonArray(period)
    }

    private fun loadKLineCandles(stockSymbol: String, chartType: StockChartType): List<KLineCandle> {
        val kLineSymbol = tencentKLineSymbol(stockSymbol)
        val period = kLinePeriod(chartType)
        val json = HttpClientPool.getInstance().get(TENCENT_K_LINE_URL.format(kLineSymbol, period, K_LINE_LIMIT))
        val data = JsonParser.parseString(json).asJsonObject.getAsJsonObject("data")
        val stockData = data.getAsJsonObject(kLineSymbol)
        val rows = parseKLineArray(stockData, chartType) ?: return emptyList()
        return rows.mapNotNull {
            val row = it.asJsonArray
            if (row.size() < 6) {
                null
            } else {
                KLineCandle(
                    row[0].asString,
                    row[1].asDouble,
                    row[2].asDouble,
                    row[3].asDouble,
                    row[4].asDouble,
                    row[5].asDouble
                )
            }
        }
    }

    private fun parseJsonObject(json: String): JsonObject {
        val normalizedJson = if (json.trimStart().startsWith("{")) {
            json
        } else {
            json.substringAfter("=", json)
        }
        return JsonParser.parseString(normalizedJson).asJsonObject
    }

    private fun loadMinutePoints(stockSymbol: String): Pair<String, List<MinuteLinePoint>> {
        val minuteSymbol = tencentKLineSymbol(stockSymbol)
        val url = if (minuteSymbol.startsWith("us")) {
            TENCENT_US_MINUTE_URL.format(minuteSymbol)
        } else {
            TENCENT_MINUTE_URL.format(minuteSymbol)
        }
        val json = HttpClientPool.getInstance().get(url)
        val data = parseJsonObject(json).getAsJsonObject("data")
        val stockData = data.getAsJsonObject(minuteSymbol)
        val minuteData = stockData.getAsJsonObject("data")
        val date = minuteData.get("date")?.asString.orEmpty()
        val rows = minuteData.getAsJsonArray("data") ?: return date to emptyList()
        val points = rows.mapNotNull {
            val parts = it.asString.trim().split(Regex("\\s+"))
            if (parts.size < 3 || parts[0].length < 3) {
                null
            } else {
                MinuteLinePoint(parts[0], parts[1].toDouble(), parts[2].toDouble())
            }
        }
        return date to points
    }

    private fun loadStockChart(label: JLabel, chartUrl: String) {
        label.preferredSize = Dimension(560, 360)
        label.horizontalAlignment = SwingConstants.CENTER
        label.verticalAlignment = SwingConstants.CENTER
        if (chartUrl.isBlank()) {
            label.text = "K line chart url is empty."
            return
        }
        try {
            val icon = ImageIcon(HttpClientPool.getInstance().getBytes(chartUrl))
            if (icon.iconWidth <= 0 || icon.iconHeight <= 0) {
                throw IllegalStateException("K line chart image is empty.")
            }
            label.icon = icon
            label.text = null
            label.preferredSize = Dimension(icon.iconWidth, icon.iconHeight)
        } catch (e: Exception) {
            label.icon = null
            label.text = "<html>K line chart load failed.<br/>$chartUrl</html>"
            NotificationUtil.infoBalloon(e.message)
        }
    }

    private fun stockChartComponent(stockSymbol: String, chartType: StockChartType): JComponent {
        if (chartType == StockChartType.Minute) {
            return try {
                val (date, points) = loadMinutePoints(stockSymbol)
                if (points.isEmpty()) {
                    JLabel("Minute chart data is empty.").apply {
                        preferredSize = Dimension(560, 360)
                        horizontalAlignment = SwingConstants.CENTER
                        verticalAlignment = SwingConstants.CENTER
                    }
                } else {
                    MinuteLineChartPanel(points, date)
                }
            } catch (e: Exception) {
                JLabel("<html>Minute chart load failed.<br/>${e.message}</html>").apply {
                    preferredSize = Dimension(560, 360)
                    horizontalAlignment = SwingConstants.CENTER
                    verticalAlignment = SwingConstants.CENTER
                    NotificationUtil.infoBalloon(e.message)
                }
            }
        }
        return try {
            val candles = loadKLineCandles(stockSymbol, chartType)
            if (candles.isEmpty()) {
                JLabel("K line chart data is empty.").apply {
                    preferredSize = Dimension(560, 360)
                    horizontalAlignment = SwingConstants.CENTER
                    verticalAlignment = SwingConstants.CENTER
                }
            } else {
                KLineChartPanel(candles)
            }
        } catch (e: Exception) {
            JLabel("<html>K line chart load failed.<br/>${e.message}</html>").apply {
                preferredSize = Dimension(560, 360)
                horizontalAlignment = SwingConstants.CENTER
                verticalAlignment = SwingConstants.CENTER
                NotificationUtil.infoBalloon(e.message)
            }
        }
    }

    /**
     * pop up k-line charts of stock
     */
    fun popupStockChart(stockSymbol: String, chartType: StockChartType, anchor: Point) {
        if (ProjectManager.getInstance().defaultProject.isDisposed) {
            return
        }
        val tabs = JBTabsImpl(ProjectManager.getInstance().defaultProject)
        for (type in StockChartType.entries) {
            val component = stockChartComponent(stockSymbol, type)
            val tabInfo = TabInfo(component)
            tabInfo.setText(type.description)
            tabs.addTab(tabInfo)
            if (type == chartType) {
                tabs.select(tabInfo, true)
            }
        }
        JBPopupFactory.getInstance()
            .createComponentPopupBuilder(tabs, null)
            .setMovable(true)
            .setRequestFocus(true)
            .createPopup()
            .show(RelativePoint.fromScreen(anchor))
    }

}
