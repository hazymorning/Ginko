package io.github.hazymorning.ginko.ha

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class JinjaRegionTest {
    private fun parts(template: String): Triple<String, String, String> {
        val jinja = checkNotNull(JinjaRegion.of(template))
        return Triple(jinja.prefix, jinja.region, jinja.suffix)
    }

    @Test
    fun `only the Jinja from the first marker to the end of the last goes to Home Assistant`() {
        val template = "<style>p { color: red; }</style><p>{{ a }} and {% if b %}b{% endif %}</p><script>run()</script>"
        assertThat(parts(template)).isEqualTo(
            Triple(
                "<style>p { color: red; }</style><p>",
                "{{ a }} and {% if b %}b{% endif %}",
                "</p><script>run()</script>",
            ),
        )
    }

    @Test
    fun `markers at the very start and end leave nothing around the region`() {
        assertThat(parts("{% if a %}<p>a</p>{% endif %}")).isEqualTo(Triple("", "{% if a %}<p>a</p>{% endif %}", ""))
        assertThat(parts("{{ a }}\n<p>b</p>\n")).isEqualTo(Triple("", "{{ a }}", "\n<p>b</p>\n"))
        assertThat(parts("<p>b</p>\n{{ a }}")).isEqualTo(Triple("<p>b</p>\n", "{{ a }}", ""))
    }

    @Test
    fun `a template that is only Jinja is all region`() {
        assertThat(parts("{{ states('sensor.a') }}")).isEqualTo(Triple("", "{{ states('sensor.a') }}", ""))
        assertThat(parts("{%- set a = 1 -%}{{ a }}")).isEqualTo(Triple("", "{%- set a = 1 -%}{{ a }}", ""))
    }

    @Test
    fun `whitespace control at the region's edges takes the whitespace next to it along`() {
        assertThat(parts("<p>\n  {{- a -}}\n  </p>")).isEqualTo(Triple("<p>", "\n  {{- a -}}\n  ", "</p>"))
        assertThat(parts("<p>\n  {%- if a %}a{% endif %}\n</p>"))
            .isEqualTo(Triple("<p>", "\n  {%- if a %}a{% endif %}", "\n</p>"))
        assertThat(parts("<p>\n  {% if a %}a{% endif -%}\n</p>"))
            .isEqualTo(Triple("<p>\n  ", "{% if a %}a{% endif -%}\n", "</p>"))
        assertThat(parts("<p> {{ a }} {{- b -}} {{ c }} </p>"))
            .isEqualTo(Triple("<p> ", "{{ a }} {{- b -}} {{ c }}", " </p>"))
        assertThat(parts("<p>{{ a }} {#-#} b</p>")).isEqualTo(Triple("<p>", "{{ a }} {#-#} ", "b</p>"))
        assertThat(parts("<p>{{ a }}</p><p>a -}} b</p>")).isEqualTo(Triple("<p>", "{{ a }}</p><p>a -}} ", "b</p>"))
    }

    @Test
    fun `the next line character U+0085 is whitespace to Jinja`() {
        assertThat(parts("a\u0085{{- b }}")).isEqualTo(Triple("a", "\u0085{{- b }}", ""))
    }

    @Test
    fun `comments are Jinja too, also with whitespace control`() {
        assertThat(parts("<p>a {# note #}</p>")).isEqualTo(Triple("<p>a ", "{# note #}", "</p>"))
        assertThat(parts("<p>a\n{#- note -#}\nb</p>")).isEqualTo(Triple("<p>a", "\n{#- note -#}\n", "b</p>"))
        assertThat(parts("<p>{# note #} {{ a }}</p>")).isEqualTo(Triple("<p>", "{# note #} {{ a }}", "</p>"))
    }

    @Test
    fun `line breaks are Jinja's, also in the text around the region`() {
        assertThat(parts("<pre>\r{{ a }}\r\n</pre>")).isEqualTo(Triple("<pre>\n", "{{ a }}", "\n</pre>"))
    }

    @Test
    fun `a template without markers is never sent`() {
        assertThat(JinjaRegion.of("<p>a { b } c }} d %} e #}</p>")).isNull()
        assertThat(JinjaRegion.of("")).isNull()
    }

    @Test
    fun `closing markers before the first opening one are text`() {
        assertThat(parts("<style>@media (x) { a { b: c }}</style>{{ a }}"))
            .isEqualTo(Triple("<style>@media (x) { a { b: c }}</style>", "{{ a }}", ""))
    }

    @Test
    fun `a marker that is never closed takes the rest, so that Home Assistant reports it`() {
        assertThat(parts("<p>{{ a }}</p>{{ b </p>")).isEqualTo(Triple("<p>", "{{ a }}</p>{{ b </p>", ""))
        assertThat(parts("<p>{% if a </p>")).isEqualTo(Triple("<p>", "{% if a </p>", ""))
        assertThat(parts("<p>{#}</p>")).isEqualTo(Triple("<p>", "{#}</p>", ""))
    }

    @Test
    fun `Home Assistant renders the region with autoescape and its result goes back between prefix and suffix`() {
        val jinja = checkNotNull(JinjaRegion.of("<p>\n  {% if a %} an{% endif %}\n</p>"))
        assertThat(jinja.request).isEqualTo("|{% autoescape true %}{% if a %} an{% endif %}{% endautoescape %}|")
        assertThat(jinja.splice("| an|").html).isEqualTo("<p>\n   an\n</p>")
        assertThat(checkNotNull(JinjaRegion.of("<p>\n  {{- a -}}\n</p>")).splice("|A|").html).isEqualTo("<p>A</p>")
    }

    @Test
    fun `lines around Home Assistant's answer are found in the template, however long the answer is`() {
        val template = "<h1>\n<p>\n{%- for a in b %}\n{{ a }}\n{%- endfor %}\n</p>\n<script>\nmissing();\n</script>"
        val jinja = checkNotNull(JinjaRegion.of(template))
        for (answer in listOf("||", "|\nA|", "|\nA\nB\nC\nD\nE|")) {
            val document = jinja.splice(answer)
            for (text in listOf("<h1>", "</p>", "missing();")) {
                assertThat(document.lineInTemplate(document.html.lineOf(text))).isEqualTo(template.lineOf(text))
            }
        }
    }

    private fun String.lineOf(text: String) = substringBefore(text).lines().size
}
