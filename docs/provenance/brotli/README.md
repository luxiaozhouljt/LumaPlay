# Brotli Java 解码器 0.1.2 来源核对

仓库的 [dec-0.1.2.jar](../../../app/libs/dec-0.1.2.jar) 与 [Maven Central 的 org.brotli:dec:0.1.2](https://central.sonatype.com/artifact/org.brotli/dec/0.1.2) 二进制逐字节相同。JAR 内的 `META-INF/maven/org.brotli/dec/pom.xml` 与发布的模块 POM 相同。父 POM 标明 MIT License，源码仓库指向 google/brotli。

同版源码包的 15 个 Java 文件逐一匹配 [google/brotli 的 4363f2d 提交](https://github.com/google/brotli/commit/4363f2d74b8af198f78b08e10cd0b3ead48af590)。每个文件的头注均标明 MIT 并指向 LICENSE，见 [Decode.java](https://github.com/google/brotli/blob/4363f2d74b8af198f78b08e10cd0b3ead48af590/java/org/brotli/dec/Decode.java)。本目录的 [LICENSE](LICENSE) 直接取自该提交根目录，保留原始 1,084 字节和 LF 换行。

| 核对文件 | SHA-256 |
| --- | --- |
| [dec-0.1.2.jar](https://repo.maven.apache.org/maven2/org/brotli/dec/0.1.2/dec-0.1.2.jar) | `615c0c3efef990d77831104475fba6a1f7971388691d4bad1471ad84101f6d52` |
| [dec-0.1.2-sources.jar](https://repo.maven.apache.org/maven2/org/brotli/dec/0.1.2/dec-0.1.2-sources.jar) | `064ac1e41f475c1fd0479b6505f44b6e3bb044b948bddc75d56a496ebb85fbc3` |
| [dec-0.1.2.pom](https://repo.maven.apache.org/maven2/org/brotli/dec/0.1.2/dec-0.1.2.pom) | `1d3db28e001eb9a01732d0c98be062af9af536d942897a0c937984af8b4228c0` |
| [parent-0.1.2.pom](https://repo.maven.apache.org/maven2/org/brotli/parent/0.1.2/parent-0.1.2.pom) | `116f9d6632c13cd49c3f33337765075fcefa1ab911e9e2b7762736cad4a8f569` |
| [上游 LICENSE 原文](https://raw.githubusercontent.com/google/brotli/4363f2d74b8af198f78b08e10cd0b3ead48af590/LICENSE) | `3d180008e36922a4e8daec11c34c7af264fed5962d07924aea928c38e8663c94` |

## 复查与限制

1. 以二进制方式下载表中各文件。用 `Get-FileHash -Algorithm SHA256` 核对下载件、本地 JAR 和 LICENSE。上表为实测值，前四项也已对照各自下载地址追加 `.sha1` 后取得的 Central 校验值。
2. 按 ZIP 解开源码包，将每个 `org/brotli/dec/*.java` 与[该提交的 java 目录](https://github.com/google/brotli/tree/4363f2d74b8af198f78b08e10cd0b3ead48af590/java)下同路径文件逐字节比较。跳过仅在上游仓库出现的测试文件。
3. 上游 `java/org/brotli/pom.xml` 和 `java/org/brotli/dec/pom.xml` 仍使用 `0.2.0-SNAPSHOT`，仅在比较时将这三处版本替换为 `0.1.2`，即可逐字节匹配发布的父、子 POM。该提交能定位相同源码和许可原文，尚不能据此确定发布时唯一的 Git 提交。本次未重建 JAR 或验证发布者签名。
