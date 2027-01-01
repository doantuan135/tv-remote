package vn.giadinh.tvremote.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class YouTubeSearchTest {
    @Test fun `parses videos deduplicates and tolerates script text in title`() {
        val html = """
            <html><script>var ytInitialData = {
              "contents": {
                "twoColumnSearchResultsRenderer": {
                  "primaryContents": {
                    "sectionListRenderer": {
                      "contents": [
                        {
                          "itemSectionRenderer": {
                            "contents": [
                              {
                                "videoRenderer": {
                                  "videoId": "A_KFA4tu-Sw",
                                  "title": {"runs": [{"text": "Nhạc Bolero </script> Tuyển Chọn"}]},
                                  "ownerText": {"runs": [{"text": "Kênh Nhạc"}]},
                                  "lengthText": {"simpleText": "1:32:47"}
                                }
                              },
                              {
                                "videoRenderer": {
                                  "videoId": "A_KFA4tu-Sw",
                                  "title": {"runs": [{"text": "Trùng lặp"}]},
                                  "ownerText": {"runs": [{"text": "Kênh Nhạc"}]}
                                }
                              },
                              {
                                "videoRenderer": {
                                  "videoId": "scLrgOSHvFU",
                                  "title": {"simpleText": "Trực tiếp VTV"},
                                  "ownerText": {"simpleText": "VTV"}
                                }
                              },
                              {
                                "videoRenderer": {
                                  "videoId": "bad",
                                  "title": {"simpleText": "Mã lỗi"}
                                }
                              }
                            ]
                          }
                        }
                      ]
                    }
                  }
                }
              }
            };</script></html>
        """.trimIndent()

        val videos = YouTubeSearch.parseResults(html, limit = 5)
        assertEquals(2, videos.size)
        assertEquals(YouTubeVideo("A_KFA4tu-Sw", "Nhạc Bolero </script> Tuyển Chọn", "Kênh Nhạc", "1:32:47"), videos[0])
        assertEquals(YouTubeVideo("scLrgOSHvFU", "Trực tiếp VTV", "VTV", null), videos[1])
    }

    @Test fun `handles missing or broken html gracefully`() {
        assertEquals(emptyList(), YouTubeSearch.parseResults("<html>nothing here</html>"))
        assertNull(YouTubeSearch.extractJsonObject("var ytInitialData = {unclosed", "var ytInitialData = "))
    }
}
