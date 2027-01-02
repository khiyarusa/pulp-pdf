// Pulp code viewer sample
package demo

data class Book(val title: String, val pages: Int = 1)

fun openBook(name: String): Book {
    val pages = 128
    return Book(title = name, pages = pages)
}

/* Highlighting happens in Rust */
val label = "Offline first"
