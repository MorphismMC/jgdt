plugins {
    id("jgdt.bom")
}

description = "Bill of Materials (BOM) for jgdt modules"

dependencies {
    constraints {
        api(project(":modules:renderdoc"))
        api(project(":modules:tracy"))
        api(project(":modules:nvtx"))
        api(project(":modules:itt"))
        api(project(":modules:pix"))
        api(project(":modules:signpost"))
        api(project(":modules:jfr"))
        api(project(":modules:aftermath"))
        api(project(":modules:profiler"))
    }
}
