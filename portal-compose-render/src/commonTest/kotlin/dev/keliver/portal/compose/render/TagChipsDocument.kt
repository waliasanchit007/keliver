// Written by SampleCardDocumentTest (jvmTest) from the tag chips sample through portal-ingest. Do not edit:
// run :portal-compose-render:jvmTest -Ped0.updateGolden=true and review the diff.
package dev.keliver.portal.compose.render

internal const val TAG_CHIPS_DOCUMENT: String = """{
    "kind": "dev.keliver.portal.document.DocNode.Widget",
    "handle": -4,
    "type": "dev.keliver.compose.foundation.layout.FlowRow#9",
    "props": {
        "horizontalArrangement": {
            "kind": "dev.keliver.portal.document.PropValue.Lit",
            "tag": "c",
            "s": "{\"sp\":6}"
        },
        "verticalArrangement": {
            "kind": "dev.keliver.portal.document.PropValue.Lit",
            "tag": "c",
            "s": "{\"sp\":6}"
        }
    },
    "children": [
        {
            "kind": "dev.keliver.portal.document.DocNode.Widget",
            "handle": -3,
            "type": "Repeat",
            "props": {
                "items": {
                    "kind": "dev.keliver.portal.document.PropValue.Lit",
                    "tag": "s",
                    "s": "tags"
                },
                "item": {
                    "kind": "dev.keliver.portal.document.PropValue.Lit",
                    "tag": "s",
                    "s": "tag"
                }
            },
            "children": [
                {
                    "kind": "dev.keliver.portal.document.DocNode.Widget",
                    "handle": -2,
                    "type": "dev.keliver.compose.foundation.layout.Box#1",
                    "modifiers": {
                        "0:clip#23": {
                            "kind": "dev.keliver.portal.document.PropValue.Lit",
                            "tag": "b",
                            "b": true
                        },
                        "0:clip#23.shape": {
                            "kind": "dev.keliver.portal.document.PropValue.Lit",
                            "tag": "c",
                            "s": "{\"rr\":[\"50%\",\"50%\",\"50%\",\"50%\"]}"
                        },
                        "1:background#18": {
                            "kind": "dev.keliver.portal.document.PropValue.Lit",
                            "tag": "b",
                            "b": true
                        },
                        "1:background#18.color": {
                            "kind": "dev.keliver.portal.document.PropValue.Lit",
                            "tag": "c",
                            "s": "{\"ref\":\"colorScheme.secondaryContainer\"}"
                        },
                        "2:padding#2": {
                            "kind": "dev.keliver.portal.document.PropValue.Lit",
                            "tag": "b",
                            "b": true
                        },
                        "2:padding#2.horizontal": {
                            "kind": "dev.keliver.portal.document.PropValue.Lit",
                            "tag": "c",
                            "s": "10"
                        },
                        "2:padding#2.vertical": {
                            "kind": "dev.keliver.portal.document.PropValue.Lit",
                            "tag": "c",
                            "s": "4"
                        }
                    },
                    "children": [
                        {
                            "kind": "dev.keliver.portal.document.DocNode.Widget",
                            "handle": -1,
                            "type": "dev.keliver.compose.material3.Text#10",
                            "props": {
                                "text": {
                                    "kind": "dev.keliver.portal.document.PropValue.Bind",
                                    "field": "tag"
                                },
                                "fontSize": {
                                    "kind": "dev.keliver.portal.document.PropValue.Lit",
                                    "tag": "c",
                                    "s": "\"12sp\""
                                },
                                "textAlign": {
                                    "kind": "dev.keliver.portal.document.PropValue.Lit",
                                    "tag": "c",
                                    "s": "3"
                                }
                            }
                        }
                    ]
                }
            ]
        }
    ]
}"""
