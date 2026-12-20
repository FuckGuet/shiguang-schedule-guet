package com.xingheyuzhuan.shiguangschedule.data.guet

import org.junit.Assert.*
import org.junit.Test

class GuetElectricityParserTest {
    @Test fun parsesHumanReadableChallengePageInsteadOfTreatingHtmlAsElectricityData() {
        val page = GuetElectricityParser.parsePage("""<!doctype html><html><head><title>访问验证</title></head><body><h1>真人检测中</h1><p>请稍后重试</p><script>ignored()</script></body></html>""")
        assertEquals("访问验证", page.title)
        assertTrue(page.isChallenge)
        assertTrue(page.message.contains("真人检测中"))
        assertTrue(page.message.contains("请稍后重试"))
        assertFalse(page.message.contains("ignored"))
        val actualChallenge = GuetElectricityParser.parsePage("""<html><body><div style="display: none" id="uid">one-time-token</div><div>真人检测中...</div><div>自动检测请求，请耐心等待5秒完成检测</div><script>eval('challenge')</script></body></html>""")
        assertTrue(actualChallenge.isChallenge)
        assertFalse(actualChallenge.message.contains("one-time-token"))
        assertFalse(actualChallenge.message.contains("eval"))
    }

    @Test fun parsesOrdinaryHtmlAsVisiblePageTextWithoutInventingReadings() {
        val page = GuetElectricityParser.parsePage("<html><head><title>服务维护</title></head><body><p>系统维护中</p></body></html>")
        assertEquals("服务维护", page.title)
        assertFalse(page.isChallenge)
        assertEquals("系统维护中", page.message)
    }
    @Test fun parsesOnlyObservedRecordFieldsAndPreservesRawUnits() {
        val records = GuetElectricityParser.parse("""<DataTable><diffgram><NewDataSet><ds><rdate>2026-01-02</rdate><remain>12.30</remain></ds></NewDataSet></diffgram></DataTable>""")
        assertEquals(listOf(GuetElectricityRecord("2026-01-02", "12.30")), records)
    }
    @Test fun parsesAsmxDiffgramWithoutTreatingSchemaDeclarationAsRecord() {
        // Same envelope and namespaces as the user's observed GET; fixture values are synthetic.
        val body = """<?xml version="1.0" encoding="utf-8"?>
            <DataTable xmlns="http://tempuri.org/">
              <xs:schema id="NewDataSet" xmlns="" xmlns:xs="http://www.w3.org/2001/XMLSchema">
                <xs:element name="NewDataSet"><xs:complexType><xs:choice>
                  <xs:element name="ds"><xs:complexType><xs:sequence>
                    <xs:element name="rdate" type="xs:string" />
                    <xs:element name="remain" type="xs:decimal" />
                  </xs:sequence></xs:complexType></xs:element>
                </xs:choice></xs:complexType></xs:element>
              </xs:schema>
              <diffgr:diffgram xmlns:diffgr="urn:schemas-microsoft-com:xml-diffgram-v1">
                <NewDataSet xmlns="">
                  <ds diffgr:id="ds1"><rdate>2026-10-23 00:00:00</rdate><remain>12.30</remain></ds>
                  <ds diffgr:id="ds2"><rdate>2026-10-22 00:00:00</rdate><remain>10.25</remain></ds>
                </NewDataSet>
              </diffgr:diffgram>
            </DataTable>""".trimIndent()
        assertEquals(listOf(GuetElectricityRecord("2026-10-23 00:00:00", "12.30"),
            GuetElectricityRecord("2026-10-22 00:00:00", "10.25")), GuetElectricityParser.parse(body))
    }
    @Test fun parsesTenRowsWithObservedSchoolXmlNamespacesAndPreservesDecimals() {
        val rows = listOf("249.93", "256.46", "268.95", "290.36", "15.12", "42.64", "71.36", "94.78", "108.45", "130.20")
        val xml = """<?xml version="1.0" encoding="utf-8"?>
            <DataTable xmlns="http://tempuri.org/">
              <xs:schema id="NewDataSet" xmlns="" xmlns:xs="http://www.w3.org/2001/XMLSchema" xmlns:msdata="urn:schemas-microsoft-com:xml-msdata">
                <xs:element name="NewDataSet" msdata:IsDataSet="true" msdata:MainDataTable="ds" msdata:UseCurrentLocale="true" />
              </xs:schema>
              <diffgr:diffgram xmlns:msdata="urn:schemas-microsoft-com:xml-msdata" xmlns:diffgr="urn:schemas-microsoft-com:xml-diffgram-v1">
                <NewDataSet xmlns="">
                  ${rows.mapIndexed { index, value -> "<ds diffgr:id=\"ds${index + 1}\" msdata:rowOrder=\"$index\"><rdate>2026-10-${23 - index} 00:00:00</rdate><remain>$value</remain></ds>" }.joinToString("\n")}
                </NewDataSet>
              </diffgr:diffgram>
            </DataTable>""".trimIndent()
        val records = GuetElectricityParser.parse(xml)
        assertEquals(10, records.size)
        assertEquals(GuetElectricityRecord("2026-10-23 00:00:00", "249.93"), records.first())
        assertEquals(GuetElectricityRecord("2026-10-14 00:00:00", "130.20"), records.last())
    }
    @Test fun rejectsUnknownOrUnsafeXmlWithoutInventingData() {
        assertThrows(IllegalArgumentException::class.java) {
            GuetElectricityParser.parse("<root><row><date>today</date></row></root>")
        }
        assertThrows(IllegalArgumentException::class.java) {
            GuetElectricityParser.parse("<DataTable><ds><rdate>fake</rdate><remain>0</remain></ds></DataTable>")
        }
        assertThrows(IllegalArgumentException::class.java) {
            GuetElectricityParser.parse("<DataTable><diffgram><NewDataSet><ds><rdate>x</rdate><remain>0</remain></ds></NewDataSet></diffgram><diffgram><NewDataSet /></diffgram></DataTable>")
        }
        assertThrows(IllegalArgumentException::class.java) {
            GuetElectricityParser.parse("<!DOCTYPE x [<!ENTITY e SYSTEM 'file:///etc/passwd'>]><root>&e;</root>")
        }
        assertThrows(IllegalArgumentException::class.java) {
            GuetElectricityParser.parse("<root>${"x".repeat(262_145)}</root>")
        }
    }
    @Test fun rejectsMoreThanRequestedRecordsInsteadOfSilentlyDroppingTail() {
        val rows = (1..11).joinToString("") { "<ds><rdate>synthetic-$it</rdate><remain>$it</remain></ds>" }
        assertThrows(IllegalArgumentException::class.java) {
            GuetElectricityParser.parse("<DataTable><diffgram><NewDataSet>$rows</NewDataSet></diffgram></DataTable>")
        }
    }
    @Test fun electricityLookupDoesNotRequireAnAcademicAccountOrConsentFlag() {
        val service = GuetCampusServices.entries.single { it.title == "电费查询" }
        assertTrue(service.status.contains("只读查询"))
        assertTrue(service.detail.contains("不发送教务凭据"))
        assertTrue(service.detail.contains("原生 GET"))
    }
    @Test fun acceptsOnlyBoundedCompleteRoomCodes() {
        assertTrue(GuetElectricityRequest.validCode("A01-0203"))
        assertFalse(GuetElectricityRequest.validCode(""))
        assertFalse(GuetElectricityRequest.validCode("room 101"))
        assertFalse(GuetElectricityRequest.validCode("A".repeat(33)))
        assertEquals("http://sdcx.guet.edu.cn", GuetElectricityRequest.BASE)
        assertEquals("http://sdcx.guet.edu.cn/yktserver/ecardserv/ykt.asmx/GetYDLSByRoomno?roomno=y9516&n=10",
            GuetElectricityRequest.queryUrl("y9516"))
    }
}
