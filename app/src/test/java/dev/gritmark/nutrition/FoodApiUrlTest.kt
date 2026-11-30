package dev.gritmark.nutrition

import dev.gritmark.nutrition.api.FoodApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class FoodApiUrlTest {
    /**
     * Regression: searches including "Survey (FNDDS)" got intermittent HTTP 400 from USDA.
     * Keep the request to the data types that answer reliably, and encode user text properly.
     */
    @Test fun searchUrl() {
        val url = FoodApi.searchUrl("greek yogurt (plain)")
        assertEquals(listOf("Foundation,SR Legacy,Branded"), url.queryParameterValues("dataType"))
        assertFalse(url.toString(), url.toString().contains("FNDDS"))
        assertEquals("greek yogurt (plain)", url.queryParameter("query"))
        assertEquals("30", url.queryParameter("pageSize"))
    }
}
