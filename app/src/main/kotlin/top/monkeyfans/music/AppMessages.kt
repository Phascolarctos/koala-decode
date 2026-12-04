package top.monkeyfans.music

/**
 * Messages produced by the data and playback layers, which have no [android.content.Context].
 * Compose screens and the notification use `strings.xml`; keeping the remaining text here avoids
 * scattering literals through the decoders and the view model.
 */
internal object AppMessages {
    const val unknownArtist = "未知歌手"
    const val emptyMusic = "暂无音乐"
    const val decodeFailed = "解码失败"
    const val noOutputFile = "未生成输出文件"
    const val playbackFailed = "无法播放该音乐"

    fun unsupportedFormat(fileName: String) = "暂不支持 $fileName 的格式"
    fun formatDisabled(format: String) = "已在配置中禁用 $format 解码器"
    fun decodeFailures(count: Int) = "$count 个文件解码失败"

    // NCM decoder errors.
    const val cannotReadSource = "无法读取源文件"
    const val invalidNcm = "不是有效的 NCM 文件"
    const val invalidKeyLength = "密钥区长度无效"
    const val incompleteKey = "密钥区不完整"
    const val keyVerificationFailed = "密钥区校验失败"
    const val missingMetadataLength = "元数据长度缺失"
    const val invalidMetadataLength = "元数据长度无效"
    const val incompleteMetadata = "元数据不完整"
    const val incompleteCover = "封面数据不完整"
    const val missingCoverLength = "封面长度缺失"
    const val invalidCoverLength = "封面长度无效"
    const val emptyAudio = "音频数据为空"
    const val invalidAudio = "音频数据无效或已损坏"
    const val incompleteAudio = "音频长度与文件记录不一致，可能不完整"
    const val cannotCreateOutput = "无法创建输出文件"
    const val cannotWriteOutput = "无法写入输出文件"
    const val invalidCipherLength = "密文长度不是 16 的倍数"
}
