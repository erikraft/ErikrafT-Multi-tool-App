package com.erikraft.tool.documents

import com.erikraft.tool.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PayloadTemplatesTest {

    private val allowedTypes = setOf(
        R.string.pdf_tools_type_script,
        R.string.pdf_tools_type_automation,
        R.string.pdf_tools_type_sqli_xss,
        R.string.pdf_tools_type_malware_simulation,
    )

    @Test
    fun identifiersAreUnique() {
        val ids = PayloadTemplates.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun everyTemplateIsRenderable() {
        assertTrue(PayloadTemplates.all.size >= 8)
        PayloadTemplates.all.forEach { template ->
            assertTrue("blank id", template.id.isNotBlank())
            assertTrue("blank name for ${template.id}", template.name.isNotBlank())
            assertTrue("blank language for ${template.id}", template.language.isNotBlank())
            assertTrue("blank code for ${template.id}", template.code.isNotBlank())
            assertTrue(
                "unexpected payload type for ${template.id}",
                template.payloadTypeRes in allowedTypes,
            )
        }
    }

    @Test
    fun lookupByNameReturnsTemplateOrNull() {
        val first = PayloadTemplates.all.first()
        assertNotNull(PayloadTemplates.byId(first.id))
        assertNull(PayloadTemplates.byId("does_not_exist"))
        assertNull(PayloadTemplates.byId(null))
    }
}
