#include <jni.h>
#include <string>
#include <vector>
#include <cstdlib>
#include "node.h"

extern "C" JNIEXPORT jint JNICALL
Java_com_lanettirr_controller_NodeBridge_startNodeWithArguments(
        JNIEnv *env,
        jclass /* clazz */,
        jobjectArray arguments) {

    jsize argument_count = env->GetArrayLength(arguments);
    int c_arguments_size = 0;
    std::vector<std::string> raw_args;
    raw_args.reserve(argument_count);

    for (jsize i = 0; i < argument_count; i++) {
        auto jstr = (jstring) env->GetObjectArrayElement(arguments, i);
        const char *cstr = env->GetStringUTFChars(jstr, nullptr);
        raw_args.emplace_back(cstr);
        c_arguments_size += raw_args.back().size() + 1;
        env->ReleaseStringUTFChars(jstr, cstr);
        env->DeleteLocalRef(jstr);
    }

    char *args_buffer = (char *) calloc(c_arguments_size, sizeof(char));
    char **argv = (char **) calloc(argument_count, sizeof(char *));
    char *current_pos = args_buffer;

    for (jsize i = 0; i < argument_count; i++) {
        argv[i] = current_pos;
        memcpy(current_pos, raw_args[i].c_str(), raw_args[i].size() + 1);
        current_pos += raw_args[i].size() + 1;
    }

    int result = node::Start(argument_count, argv);

    free(argv);
    free(args_buffer);
    return result;
}
