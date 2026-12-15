require "fileutils"

module Versions
  module_function

  def validate(platform, version)
    pattern = platform == :ios ? /\A\d+\.\d+(?:\.\d+)?\z/ : /\A\d+\.\d+\.\d+\z/
    raise "Specify a numeric #{platform} version (e.g. version:1.2.0)" unless pattern.match?(version.to_s)
    version.to_s
  end

  def prepare(platform, version)
    version = validate(platform, version)
    if platform == :ios
      path = "../ios/PrintBench Pocket.xcodeproj/project.pbxproj"
      marketing = /^(\s*MARKETING_VERSION = )([\d.]+);$/
      build = /^(\s*CURRENT_PROJECT_VERSION = )(\d+);$/
      count = 4 # Pocket and PocketLive, Debug and Release
    else
      path = "../android/app/build.gradle.kts"
      marketing = /^(\s*versionName = ")([\d.]+)"$/
      build = /^(\s*versionCode = )(\d+)$/
      count = 1
    end
    source = File.read(path)
    [marketing, build].each do |pattern|
      values = source.scan(pattern).map(&:last)
      raise "Unexpected or inconsistent version settings in #{path}" unless values.size == count && values.uniq.one?
    end
    number = source[build, 2].to_i + 1
    updated = source.gsub(marketing) { |line| line.sub(Regexp.last_match(2), version) }
    updated.gsub!(build) { |line| line.sub(Regexp.last_match(2), number.to_s) }
    File.write(path, updated)
    number
  end
end
