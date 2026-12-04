package isel.pdm.droidmentor.adapters.room

import androidx.room.TypeConverter
import isel.pdm.droidmentor.domain.chat.Author
import java.net.URI

class Converters {
    @TypeConverter
    fun fromAuthor(author: Author): String = author.name

    @TypeConverter
    fun toAuthor(value: String): Author = Author.valueOf(value)

    @TypeConverter
    fun fromUri(uri: URI?): String? = uri?.toString()

    @TypeConverter
    fun toUri(value: String?): URI? = value?.let { URI.create(it) }
}